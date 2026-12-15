#!/usr/bin/env python3
"""Build, validate, and install a controller into a local Minecraft instance."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, BadZipFile, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
MODULE = BUILD / "openwheelracing-assist.wasm"
PACKAGE = BUILD / "openwheelracing-assist-package.zip"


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
    print(f"Built / 已编译 {MODULE}", flush=True)


def run_module(java, source):
    if not MODULE.is_file():
        raise ValueError("No controller build found. Run workspace.py build first. / 未找到控制器，请先运行 workspace.py build。")
    mod_jars = sorted((ROOT / "mod").glob("*.jar"))
    if len(mod_jars) != 1:
        raise ValueError("Expected one mod JAR in mod/. Use the extracted workspace ZIP. / mod/ 中应只有一个模组 JAR，请使用解压后的工作区。")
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
            str(ROOT / source), str(MODULE),
        ], check=True)


def package():
    with tempfile.TemporaryDirectory(dir=BUILD) as temp:
        output = Path(temp) / PACKAGE.name
        with ZipFile(output, "w", compression=ZIP_DEFLATED) as archive:
            for path in (ROOT / "controller.c", ROOT / "controller_setup.h", ROOT / "ServeController.java",
                         ROOT / "README.md", ROOT / "README.zh_cn.md", MODULE):
                archive.writestr(ZipInfo(path.name), path.read_bytes(), compress_type=ZIP_DEFLATED)
        output.replace(PACKAGE)
    print(f"Review package / 审核包 {PACKAGE}")


def write_file(path, data, private=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as temp:
        staged = Path(temp) / path.name
        staged.write_bytes(data)
        if private:
            staged.chmod(0o600)
        staged.replace(path)


def install(instance, key_file):
    if not instance.is_dir():
        raise ValueError(f"Minecraft game directory does not exist / Minecraft 游戏目录不存在：{instance}")
    config = instance / "config"
    settings_file = config / "openwheelracing-wheel.json"
    settings = json.loads(settings_file.read_text(encoding="utf-8")) if settings_file.is_file() else {}
    if not isinstance(settings, dict):
        raise ValueError(f"Expected a JSON object / 应为 JSON 对象：{settings_file}")
    if key_file:
        key = key_file.read_text(encoding="ascii").strip()
        if len(key) != 43 or any(c not in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_" for c in key):
            raise ValueError("Invalid approval key / 授权密钥无效")
        write_file(config / PACKAGE.name, PACKAGE.read_bytes())
        write_file(config / "openwheelracing-assist.key", (key + "\n").encode("ascii"), private=True)
    settings["customKeyboardAssist"] = True
    write_file(settings_file, (json.dumps(settings, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
    print("Enabled custom keyboard assistance / 已启用自定义键盘辅助")


def main():
    parser = argparse.ArgumentParser(description="Build and run an OWR socket controller / 编译并运行 OWR 套接字控制器")
    commands = parser.add_subparsers(dest="command", required=True)
    build_command = commands.add_parser("build", help="Compile and validate / 编译并验证")
    default_clang = Path(os.environ["WASI_SDK_PATH"]) / "bin" / "clang" if os.getenv("WASI_SDK_PATH") else "clang"
    build_command.add_argument("--clang", default=str(default_clang))
    validate_command = commands.add_parser("validate", help="Validate the controller / 验证控制器")
    serve_command = commands.add_parser("serve", help="Start the local socket / 启动本地套接字")
    package_command = commands.add_parser("package", help="Create the review ZIP / 创建审核 ZIP")
    install_command = commands.add_parser("install", help="Enable assistance in a closed instance / 在已关闭的实例中启用辅助")
    install_command.add_argument("--instance", required=True, type=Path, help="Minecraft game directory / Minecraft 游戏目录")
    install_command.add_argument("--key-file", type=Path, help="Optional Race Monitor key file / 可选的赛事监控密钥文件")
    default_java = Path(os.environ["JAVA_HOME"]) / "bin" / "java" if os.getenv("JAVA_HOME") else "java"
    for command in (build_command, validate_command, serve_command, package_command):
        command.add_argument("--java", default=str(default_java), help="Java 21 executable / Java 21 可执行文件")
    args = parser.parse_args()
    try:
        if args.command == "install":
            install(args.instance.expanduser(), args.key_file)
        elif args.command == "serve":
            run_module(args.java, "ServeController.java")
        else:
            if args.command == "build":
                build(args.clang)
            run_module(args.java, "ValidateController.java")
            if args.command == "package":
                package()
    except (OSError, ValueError, KeyError, BadZipFile, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Workspace command failed / 工作区命令失败: {error}\n")


if __name__ == "__main__":
    main()
