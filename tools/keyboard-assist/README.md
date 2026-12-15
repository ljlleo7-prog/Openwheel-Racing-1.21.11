# Openwheel keyboard controller workspace

[简体中文](README.zh_cn.md)

Use the bundled mod with Minecraft 1.21.11, NeoForge 21.11.44 or later, and
Java 21. You also need Python 3 and Wasm-capable Clang and `wasm-ld`, both
supplied by the WASI SDK. Pass its Clang executable with `--clang` or set
`WASI_SDK_PATH` to the SDK directory. On Windows use `py -3` if that is
your Python launcher.

Edit `controller.c` for the logic and `controller_setup.h` for throttle,
braking, steering, and trail-braking settings.

## Build and test in single-player

1. Install the JAR from `mod/` in your NeoForge instance's `mods/` folder.
   Keep one copy of Openwheel Racing.
2. Close Minecraft and run these commands in the extracted workspace.

   ```sh
   python3 workspace.py build --clang "/path/to/wasi-sdk/bin/clang"
   python3 workspace.py install --instance "/path/to/game-directory"
   python3 workspace.py serve
   ```

   The last command starts the adapter on `127.0.0.1:28967`. Leave it running
   while driving.
3. Open your world. Look for **Technical check passed** and use
   `/owrinput status` to confirm custom assistance is active. Single-player
   owners can test before requesting a key.

Rebuild and restart the adapter after changes. Use `/owrinput custom off`
and re-enter to switch back to stock controls.

## Submit and race

Run `python3 workspace.py package` and submit the ZIP in `build/`. Keep the
compiled `openwheelracing-assist.wasm` at its root. Save the
director's key to a text file. With the approved ZIP still in `build/`, run
`python3 workspace.py install --instance "/path/to/game-directory" --key-file "/path/to/approval.key"`.
Keep the key outside submissions and source control. Minecraft runs the
approved module from the ZIP during races. A changed ZIP requires a new key.

For local development, teams can use another implementation language. Listen on `127.0.0.1:28967`
and read one line per connection before replying.

```text
OWR1 <session-uuid> <frame> <FL> <FR> <RL> <RR> <chassis-slip> <keys>
```

Wheel speeds are signed rad/s and chassis slip is in signed radians. Key and
command bits are throttle 1, brake 2, left 4, right 8. Reply with one
hexadecimal digit and a newline. Reset state when the session UUID changes.
Missing or late replies use raw keyboard input.
