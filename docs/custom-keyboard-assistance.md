# Custom keyboard assistance

Run `./gradlew keyboardAssistWorkspace` to produce a portable ZIP in
`build/distributions/` with the editable C controller, compiler and validation
commands, single-player installer, and matching mod JAR. See the
[workspace instructions](../tools/keyboard-assist/README.md).

[简体中文](custom-keyboard-assistance.zh_cn.md)

Custom assistance is off by default. Toggle it with `/owrinput custom on` or
`/owrinput custom off`, then reconnect. The single-player world owner can
test with only a running local controller. LAN guests and dedicated-server
players need a Race Monitor approval.

## Race approval

1. The team submits a ZIP with `openwheelracing-assist.wasm` at its root, plus
   source, settings, dependencies, and reproducible build instructions. Keep
   the same bytes after approval.
2. In Minecraft run `/owr gp status "<weekend name>"` to find the weekend UUID.
   In Race Monitor open **Championship → Edit results → Keyboard assistance
   approval**. A board director selects the scheduled race, enters the Minecraft
   weekend and driver UUIDs, and selects the reviewed ZIP. The browser computes
   its SHA-256 locally. Send the generated key privately to the driver.
3. The driver installs the ZIP as `config/openwheelracing-assist-package.zip`
   and the key as `config/openwheelracing-assist.key`, then reconnects.
   Minecraft runs the executable from inside the reviewed ZIP. The driver
   must be registered in the open Minecraft weekend
   and join in its dimension.

The website stores a hash of the random 256-bit key. The key expires after seven
days. Issuing again replaces it. The server validates through the existing
authenticated vault bridge at login and rechecks active approvals about every
30 seconds. Custom admission requires a working bridge. Rebuild with
`node private/race-monitor/build.mjs` and deploy the updated site and mod.

The client hashes and loads the exact same archive snapshot, then keeps that
executable in memory for the connection. Edits to the ZIP require a new key.
The race client only uses the loaded module for custom assistance. As with
the other technical checks, this assumes drivers use the sanctioned mod.

## Local development TCP protocol v1

Minecraft connects to `127.0.0.1:28967` per sample, writes an ASCII line, and
closes its write half.

```text
OWR1 <session-uuid> <frame> <FL> <FR> <RL> <RR> <chassis-slip> <keys>
```

Wheel speeds are signed rad/s and chassis slip is in signed radians. Use
throttle 1, brake 2, left 4, right 8 for both masks. Reply with one hexadecimal
digit and a newline. Reset state when the session UUID changes. Frame numbers
increase and may skip. Minecraft uses the response on the following tick if
it arrived in time and the keys match. Otherwise it uses raw keys.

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
shifts, and race limits such as the pit speed limit still apply. A fault uses
raw keyboard input for that tick with the built-in assists bypassed.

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
The local adapter creates a fresh instance when the socket session UUID changes.
Race mode runs the same ABI inside Minecraft.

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

## Register controller format for offline tools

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
