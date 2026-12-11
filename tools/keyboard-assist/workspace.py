#!/usr/bin/env python3
"""Build, validate, and install a controller into a local Minecraft instance."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import uuid
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
MODULE = BUILD / "openwheelracing-assist.wasm"


def build(clang):
    BUILD.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=BUILD) as temp:
        output = Path(temp) / MODULE.name
        subprocess.run([
            clang, "--target=wasm32-unknown-unknown", "-O2", "-std=c11", "-Wall", "-Wextra",
            "-nostdlib", "-Wl,--no-entry", "-Wl,--export=owr_step_v1", "-Wl,--max-memory=524288",
            "-Wl,-z,stack-size=16384", "-o", str(output), str(ROOT / "controller.c"),
        ], check=True)
        output.replace(MODULE)
    print(f"Built {MODULE}", flush=True)


def validate(java):
    if not MODULE.is_file():
        raise ValueError("No controller build found. Run workspace.py build first.")
    mod_jars = sorted((ROOT / "mod").glob("*.jar"))
    if len(mod_jars) != 1:
        raise ValueError("Expected one mod JAR in mod/. Use the extracted development workspace ZIP.")
    with tempfile.TemporaryDirectory(dir=BUILD) as temp, ZipFile(mod_jars[0]) as archive:
        metadata = json.loads(archive.read("META-INF/jarjar/metadata.json"))
        classpath = [mod_jars[0]]
        for entry in metadata["jars"]:
            if entry["identifier"]["group"] == "com.dylibso.chicory":
                path = Path(temp) / Path(entry["path"]).name
                path.write_bytes(archive.read(entry["path"]))
                classpath.append(path)
        subprocess.run([
            java, "-cp", os.pathsep.join(map(str, classpath)),
            str(ROOT / "ValidateController.java"), str(MODULE),
        ], check=True)


def profile_id(instance, player):
    if player:
        try:
            return str(uuid.UUID(player))
        except ValueError:
            pass
    cache = instance / "usercache.json"
    profiles = json.loads(cache.read_text(encoding="utf-8")) if cache.is_file() else []
    if player:
        profiles = [profile for profile in profiles if profile["name"].casefold() == player.casefold()]
    candidates = {str(uuid.UUID(profile["uuid"])) for profile in profiles}
    if not player and not candidates:
        for path in (instance / "saves").glob("*/playerdata/*.dat"):
            try:
                candidates.add(str(uuid.UUID(path.stem)))
            except ValueError:
                continue
    if len(candidates) != 1:
        raise ValueError("Could not select one player. Open and save a world first, or pass --player with your profile UUID.")
    return candidates.pop()


def write_file(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as temp:
        staged = Path(temp) / path.name
        staged.write_bytes(data)
        staged.replace(path)


def install(instance, player):
    if not instance.is_dir():
        raise ValueError(f"Minecraft game directory does not exist: {instance}")
    approval_id = profile_id(instance, player)
    config = instance / "config"
    settings_file = config / "openwheelracing-wheel.json"
    settings = json.loads(settings_file.read_text(encoding="utf-8")) if settings_file.is_file() else {}
    if not isinstance(settings, dict):
        raise ValueError(f"Expected a JSON object in {settings_file}")
    settings["customKeyboardAssist"] = True
    controller = config / MODULE.name
    approval = config / "openwheelracing-assists" / f"{approval_id}.wasm"
    module = MODULE.read_bytes()
    write_file(approval, module)
    write_file(controller, module)
    write_file(settings_file, (json.dumps(settings, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
    print(f"Installed {controller}\nApproved for {approval_id}\nEnabled custom keyboard assistance.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    build_command = commands.add_parser("build", help="Compile and validate the controller.")
    default_clang = Path(os.environ["WASI_SDK_PATH"]) / "bin" / "clang" if os.getenv("WASI_SDK_PATH") else "clang"
    build_command.add_argument("--clang", default=str(default_clang))
    validate_command = commands.add_parser("validate", help="Test the existing Wasm build in the mod runtime.")
    install_command = commands.add_parser("install", help="Validate and install to a closed Minecraft instance.")
    install_command.add_argument("--instance", required=True, type=Path, help="Minecraft game directory.")
    install_command.add_argument("--player", help="Profile UUID or a username in the instance's usercache.json.")
    default_java = Path(os.environ["JAVA_HOME"]) / "bin" / "java" if os.getenv("JAVA_HOME") else "java"
    for command in (build_command, validate_command, install_command):
        command.add_argument("--java", default=str(default_java), help="Java 21 executable.")
    args = parser.parse_args()
    try:
        if args.command == "build":
            build(args.clang)
        validate(args.java)
        if args.command == "install":
            install(args.instance.expanduser(), args.player)
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
