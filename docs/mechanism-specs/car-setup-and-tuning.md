# Car Setup and Tuning Mechanism Spec

## Purpose

- What should setup tuning let players express or optimize?

  Adjust engine/chassis/aero parameters for different feelings

- Should tuning be arcade-simple, sim-inspired, or somewhere between?

  Simulation physics

## Tunable Values

For each value, define range, effect, UI label, and downside.

| Value | Range | Positive Effect | Tradeoff | Notes |
| --- | --- | --- | --- | --- |
| Power Mode | Locked at Mode 1 | Fixed baseline output | Fuel-use tradeoff is not implemented yet | Not adjustable until the fuel system exists |
| Tyre Setup | C1-C5 | Higher compound number gives higher grip | Higher compound number wears faster | Not tunable, once made a tyre cannot be changed into other types |
| Front Wing | 3-7 degrees | More front downforce and sharper high-speed turn-in | More drag; too much front balance makes the rear less stable | Stronger influence on steering balance |
| Rear Wing | 9-15 degrees | More rear downforce and high-speed stability | More drag and less top speed | Stronger influence on total drag |
| Anti-roll Balance | 0-10 | Higher values transfer a larger share of cornering load through the front axle | High values promote understeer; low values promote oversteer | Continuous slider, 5 is neutral |
| Gearing | Preset 0-2 | Higher the mode, higher top speed | Higher the mode, higher ratio gives slower acceleration | Probably will turn into continuous ratio tuning later |
| Front Brake Bias | 50-65% | Higher values make braking more stable | Too much front bias increases front lockup/understeer; low bias destabilizes the rear | Continuous slider |

## UI Flow

- Where should tuning happen?

  On the dedicated car setup station. Insert one completed car, adjust readable sliders, review the predicted results, then press Apply Setup to begin one atomic setup operation.

## Costs and Limits

- Should tuning be free, consume parts, require time, or require track testing?

  Tuning is free for MVP, but later there might be like furnace tuning effective time cost

- Can players change setup anywhere?

  Anywhere with the assembly block for now, but might not be later

- Should setup changes persist on the item and spawned entity?

  Yes

## Feedback

- How should players understand the effect of setup changes?

  They will see through the HUD and driving experience feedback, like you can feel like the car is not accelerating that fast or reaches a top speed earlier or later

- Should the HUD show setup values?

  Yes, but on the left side or right side, not blocking primary HUD

- Should tooltips describe tradeoffs in plain language?

  There should be a handbook saying so

## Acceptance Criteria

- What must be implemented for setup tuning to become a real gameplay loop?

  The setup station has a dedicated layout rather than reusing the construction panel. Front wing, rear wing, anti-roll balance, final drive, and brake bias are readable sliders; power mode is visibly locked at 1 until fuel consumption provides a real tradeoff. One combined draft model predicts acceleration, top speed, aero grip, drag, and the resulting oversteer/understeer balance using a continuous blue-green-red scale. Aero balance compares front and rear wing, while the final handling balance also includes anti-roll and brake bias. A white marker shows the currently fitted value separately from the proposed slider value. Moving sliders is only a preview; the complete setup is applied after pressing Apply Setup. Tyre compound is not a free setup value: it comes from the fitted tyre item.

## Physical tyre replacement

Tyre replacement uses [independent jack and tyre states](physical-pit-service.md),
not a compulsory four-stage procedure. Raising/lowering preserves fitted tyres;
removal returns the actual set; installation requires an empty raised car.

## ERA slipstream and dirty air

ERA driving samples the strongest unobstructed wake from another moving car.
At full strength the wake cuts aerodynamic drag by 20%, downforce by 10%,
and air cooling at the tread and carcass by 10%. An aligned follower 20 m back
retains about 91% of its clean-air downforce, close to the FIA's initial 2026
estimate. Drag and cooling reductions are simulation calibrations. Rolling
resistance and tyre heat generation are unchanged.
[FIA 2026 wake management overview](https://www.fia.com/news/f1s-new-era-everything-you-need-know-about-how-fia-making-formula-1-more-competitive-more)
DRS and setup coefficients compose with these multipliers. CLASSIC and DYNAMIC
retain clean-air behavior. Accepted client driving computes its own wake; AI uses
the same solver on the server. Client wake geometry uses the shared remote-car pose.

A same-direction leader produces full distance strength within 8 blocks of its
centre, then fading faster with distance to zero at 40 blocks. Wake half-width is 1.5 + 0.05 times
longitudinal distance, with a linear lateral fade. Vertical separation fades to
zero at 1.5 blocks; heading-of-motion alignment fades between dot products 0.8
and 1. Speed strength ramps from zero at 10 m/s to full at 30 m/s using the slower
car. Cars ahead of the leader, stopped cars and recovery/service cars produce no
wake. Solid collision shapes between cars block it. Multiple wakes use the
strongest value rather than stacking. Unit tests cover caps, range, offset,
height, opposing motion and speed fades. Remote latency can still affect the
estimated wake; live multiplayer balance remains to be assessed.


## ERA control profiles

The pause-menu Openwheel Setup provides separate brake-pressure and throttle-limit curves at
60 km/h intervals from 0 to 360 km/h. Each curve can reference all four tires, the
front axle, or the rear axle. The graph uses predicted dry-track grip. While driving,
each percentage is applied to the live grip remaining after lateral tire force,
including the effects of load, temperature, wear, and track conditions.
Axle references are converted to total brake demand using brake distribution, or
to rear-drive demand using the car's static weight distribution. Reset sets all
points to 97%, with all four tires as the brake reference and the rear axle for
throttle. The configured curves apply in ERA only.

When enabled, ABS limits each wheel's brake request to its available longitudinal
grip, and TC limits each driven wheel's propulsion request to its available grip.
With the corresponding assist off, the driver can set points above 100% to
request wheelspin or lockup.

Done in the profile editor returns to Openwheel Setup. Done there saves the curves
to the client's controls configuration and applies them to the driver's current car.

The Steering tab edits absolute road-wheel angles in quarter-degree steps at
the same seven speed points. Values interpolate linearly between points. At
full input, the configured angle is the target before the 8/9 cockpit ratio
trim and mechanical limits. Countersteer recovery can provide additional lock.
Reset restores the adaptive factory steering. In ERA that uses 20% more
angle through 60 km/h and 20% less from 300 km/h, with a smooth transition
between them and a cap at mechanical travel. Earlier percentage curves are
converted using the editor's nominal starting angles. The steering curve is
stored with the other client control profiles and applies in ERA only.

The throttle override works in ERA and CLASSIC. While held, it bypasses traction-control
cuts and any fitted ERA throttle curve. The RPM limiter stays active. With the car nearly stopped in first
gear, simultaneous brake and throttle use the front brakes to hold the car
while the rear tires spin.
After release, residual rear wheelspin produces a forward contact force and
an opposing torque on the wheels until they regain rolling grip.

## ERS overtake power

Attack defaults to 300 kW. In a running Grand Prix Race, crossing the finish
line within one second after another participant unlocks up to 350 kW until
the driver's next finish crossing. The Race Director's attack limit still
applies. The cockpit displays Overtake Active while the higher limit is available.

Braking recovery is scaled by each rear wheel's rolling speed relative to its
contact patch's travel speed. A locked rear wheel contributes no recovery.

Openwheel Setup's **Trail-braking steering (ERA)** slider controls how much
steering the driver retains under partial braking. It defaults to 0%. At 100% the braking
correction mostly reduces the steering target during light braking, so it
does not pull the rack back every tick. At 0% the previous steering reduction
applies. The effect is smaller at full braking, including digital brake input. ABS and the rear-brake
stability controls continue to act on the available tyre grip.

## Renewed Balance & Hardware/Curve Coherence

- **No Dominant Setup Combination:**
  - **Wings (`3–7°` FW / `9–15°` RW):** Neutral (`5° / 12°`) retains exact `1.00 / 1.00` parity. High wing angles incur diminishing downforce returns and quadratic induced drag (`+19%` Cl vs `+24%` Cd at max wing), while low wing cuts drag (`−17%`) at a downforce cost (`−22%`).
  - **Final Drive (`0–2`):** Rebalanced to `±4.5%` acceleration punch vs `±5.5%` top-speed ceiling (removing the previous `+10%` short-gear power exploit) so short gearing wins tight circuits and long gearing wins long straights.
  - **Anti-roll (`0–10`) & Brake Bias (`50–65%`):** Trade front/rear lateral and longitudinal load share (understeer/stability vs rotation/oversteer) with no universal optimum.
- **Pre- and Post-Development Compatibility:** `CarSetupPrediction.combinedWithHardware` and the renewed dark-deepslate Car Setup Station (`CarAssemblyScreen`) work identically on legacy/stock cars (`CarHardware.LEGACY`) and cars fitted with R&D-developed hardware parts, displaying fitted part models alongside live **ERA Curves** (`PedalProfileScreen` previewing the current draft setup) and **Controls & Hotkeys** (`OpenwheelSetupScreen`).
