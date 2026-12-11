# Custom keyboard assistance

Run `./gradlew keyboardAssistWorkspace` to produce a portable ZIP in
`build/distributions/` with the editable C controller, compiler and validation
commands, single-player installer, and matching mod JAR. See the
[workspace instructions](../tools/keyboard-assist/README.md).

Custom assistance is off by default. Use `/owrinput custom on` or
`/owrinput custom off` and reconnect. The client reads the preference at
technical admission and pins the approved controller for that connection.
To change the preference without joining a world, close Minecraft and set
`customKeyboardAssist` in `config/openwheelracing-wheel.json` to `true` or `false`.

1. Start from the [C controller template](../tools/keyboard-assist/controller.c)
   or implement the same export in another language that targets freestanding
   WebAssembly, such as Rust. Publish the source, toolchain version, build flags,
   and dependencies needed to reproduce the exact module.
2. Install the compiled file as `config/openwheelracing-assist.wasm` in the
   driver's Minecraft instance.
3. After review, the server operator copies the exact same file to
   `config/openwheelracing-assists/<player UUID>.wasm` on the server. A missing
   approval file, a different SHA-256 hash, or a failed behavioral probe rejects
   custom admission. Players can still connect with custom assistance off.

Existing `.owra` controllers can use the same paths with the `.owra` extension.
At each location a `.wasm` file takes precedence if both files exist.

The technical challenge compares the file hash and the results of sixteen
controller invocations over nonce-derived frames. The server runs those
invocations at entry. During driving the client executes the program and the
server validates the digital command fields in the existing driving packets.
Admission assumes a sanctioned client and provides no proof of the physical
device behind a key event or of code execution after login.

## Driving behavior

The controller sees the local car's wheel speeds and chassis slip angle plus
four keys. It can suppress a pedal whose key is held and suppress or reverse
steering while exactly one steering key is held. Brake wins if both pedal
commands are set. Opposing steering commands cancel.

Commands act as raw full or released pedals and fixed full-lock left, center, or
right steering. OWR bypasses its keyboard curves, setup pedal and steering
curves, ABS (including low-speed rear ABS), traction control, keyboard stability
corrections, yaw assistance, automatic shifting, automatic lift-and-coast, and
throttle override. Tyre and drivetrain physics, physical car setup, manual
shifts, and race limits such as the pit speed limit still apply. A fault switches
to raw keyboard input for that connection, with the same built-in assists
bypassed.

## WebAssembly controller ABI v1

Export this function.

```c
unsigned owr_step_v1(double front_left, double front_right,
                     double rear_left, double rear_right,
                     double chassis_slip, unsigned keys);
```

Wheel angular speeds are signed rad/s and chassis slip is signed radians.
The key mask and return mask use the same four bits, throttle 1, brake 2,
left 4, and right 8. Use globals or linear memory for state across ticks.
The sandbox resets the instance on the same boundaries as the register
controller described below.

### C reference controller and engineer settings

The C reference controller uses the middle two wheel speeds to estimate the
current speed in wheel rad/s. It linearly interpolates three separate curves
for throttle, brake, and steering. Each curve produces a duty from zero to one.
The controller emits full or released commands over successive ticks to
approximate that duty. At Minecraft's nominal 20 ticks per second, the pulses
can feel coarser than a continuous pedal or steering curve.

When the driver holds brake and one steering key, the controller progressively
reduces brake duty and adds a small steering boost. The boost fades as chassis
slip approaches the configured cutoff. Releasing either input or reversing
steering resets the trail-braking timer. The reference controller demonstrates
these behaviors within the digital API. The stock assists use continuous values
inside the physics simulation.

Set the three curves' keypoints, trail release duration, maximum brake release,
steering boost, and slip cutoff in
[`controller_setup.h`](../tools/keyboard-assist/controller_setup.h). These are
engineer-entered settings stored in the module at build time. Keypoint speeds
must be strictly increasing. Publish the settings with the controller source.
Changing them requires rebuilding and approving the updated module.

Build with a Wasm-capable Clang and linker.

```sh
clang --target=wasm32-unknown-unknown -O2 -nostdlib \
  -Wl,--no-entry -Wl,--export=owr_step_v1 -Wl,--max-memory=524288 \
  -Wl,-z,stack-size=16384 -o openwheelracing-assist.wasm tools/keyboard-assist/controller.c
```

The module can use up to 128 KiB on disk, one private memory capped at 512 KiB,
and one private function table capped at 256 entries. Modules must have zero
imports and no start section. The interpreter budgets 12,000 units per tick,
charging 256 per memory or table bulk operation or growth operation and one
per other instruction. A trap, exhausted budget, or output outside 0–15
triggers the raw-keyboard fallback.

## Register controller format v1

The first line is `owr-assist 1`. Each subsequent line has one instruction.
Blank lines and text following `#` are ignored. Registers contain IEEE 754
double-precision numbers. Registers `r9` through `r63` are mutable, start at
zero, and persist across ticks. They reset when the driver changes cars, opens a
screen or pauses, or the motion epoch changes. Input registers are read-only.

| Registers | Input |
| --- | --- |
| `r0`–`r3` | Signed wheel angular speeds in radians per second, front-left, front-right, rear-left, rear-right. The values start at zero before the simulation initializes the wheels. |
| `r4` | Signed chassis slip angle in radians, positive toward the car's right. Zero below 1 m/s planar speed. Reverse travel uses the same forward-axis reference. |
| `r5`–`r8` | Throttle, brake, left, right key states. Each is 0 or 1. |

| Instructions | Operands |
| --- | --- |
| `CONST` | Destination, finite numeric literal |
| `MOV`, `ABS` | Destination, source |
| `ADD`, `SUB`, `MUL`, `DIV`, `MIN`, `MAX`, `LT` | Destination, left operand, right operand. `LT` writes 1 if true and 0 otherwise. |
| `JUMP` | Target instruction number, starting at 1 |
| `JZ` | Source, target instruction number. Jumps if the source is zero. |
| `RETURN` | Source containing an integer command mask from 0 through 15. Bit values are 1 for throttle, 2 for brake, 4 for left, and 8 for right. |

Execution starts at instruction 1 each tick. The program must end with a
`RETURN` instruction and fit within 32 KiB and 512 instructions. Each tick has
a budget of 2,048 executed instructions. A non-finite calculation, invalid
return value, or exhausted budget faults the runner. The program has no host
calls, filesystem or network access.

Use the [pass-through controller](../tools/keyboard-assist/pass-through.owra)
as a baseline for testing input and admission. It forwards the key states
as digital commands. The stock controller uses continuous pedal values,
steering angles, and physics data beyond this interface, so its behavior
cannot be reproduced exactly by a v1 controller.
