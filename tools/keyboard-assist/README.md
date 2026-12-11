# Openwheel keyboard controller workspace

Use the bundled mod with Minecraft 1.21.11, NeoForge 21.11.44 or later, and
Java 21. The workspace commands also need Python 3 and a Wasm-capable Clang
with `wasm-ld`. The WASI SDK supplies both compiler tools. Pass the path to
its Clang executable with `--clang` or set `WASI_SDK_PATH` to the SDK directory.
The examples use `python3`. On Windows use `py -3` if that is your Python launcher.

Edit [controller.c](controller.c) for the control logic and
[controller_setup.h](controller_setup.h) for the throttle, steering, and
braking keypoints and trail-braking settings. The controller keeps state
between ticks and issues full or released digital commands.

## Build and check

```sh
python3 workspace.py build --clang "/path/to/wasi-sdk/bin/clang"
python3 workspace.py validate
```

Build writes `build/openwheelracing-assist.wasm` and runs validation.
Validation uses the same controller runtime shipped in the bundled mod.
It runs the login probe, exercises held inputs and trail braking at five wheel
speeds, and prints the measured command duties and the module's SHA-256.
You can pass `--java` if Java 21 is outside your normal executable path.

## Test in single-player

1. Install the JAR from `mod/` in the `mods/` folder of your NeoForge instance.
   Use the included version of Openwheel Racing and keep only one copy of the mod.
2. Open and save a single-player world once with the account you will use.
   Close Minecraft before installing or updating the controller.
3. From this workspace, run:

   ```sh
   python3 workspace.py install --instance "/path/to/minecraft/game-directory"
   ```

   Use the launcher instance's **game directory**, the folder containing
   `mods/`, `config/`, and `saves/`. If the installer finds multiple profiles,
   add `--player <UUID>` or use a username listed in that instance's
   `usercache.json`. For a repository development client, use the repo's
   `run/` directory as the instance.
4. Relaunch Minecraft and open the world. Look for **Technical check passed**
   and run `/owrinput status` to confirm that the custom keyboard controller is
   active. Drive the same corner with throttle, brake, steering, and combined
   brake and steering to evaluate your settings.

The installer validates the build, copies it to
`config/openwheelracing-assist.wasm`, writes identical bytes to
`config/openwheelracing-assists/<player UUID>.wasm` for the integrated server,
and enables custom assistance in your input settings. Running it again
updates those files after your next build. To return to stock assistance,
run `/owrinput custom off` and re-enter the world.

The offline check verifies execution and output at sample inputs. Use the
single-player run to evaluate handling. For an external server, give the
operator the module, controller source, settings header, and compiler version
so they can review and reproduce your build.
