# Rubber and Tyres Mechanism Spec

## Purpose

- Should rubber primarily support tyres, track parts, seals, belts, or other racing components?

  Tyres and barriers currently

- Should tyres be consumable, repairable, upgradeable, or permanent?

  Consumable, not repairable, not upgradeable, but can decompose into equivalent amount of rubber

## Rubber Source

- Does rubber come from crude oil refining, trees, both, or another process?

  Refinement, you can choose a specific type of tree to make it occasionally drop crude rubber

- Should natural rubber exist separately from synthetic rubber?

  Not for now

- How early should players access rubber?

  Early-mid I believe, early relative to all other components

## Tyre Crafting

- What ingredients make tyres?

  Iron and rubber, rubber more

- How many tyres should one car require?

  4

- Should different tyre compounds exist?

  Yes, but I will specify later, maybe we can add a tyre refinery station for specifying tyre compound

- Should wet/dry/off-road tyres exist later?

  Yes

## Tyre Wear

- How should tyre wear affect grip, braking, and steering?

  Lost grip and increase drag as it wears

- Can players repair worn tyres?

  Not 100% worn: it will just drop into equivalent rubber

- Does tyre wear persist when the car is converted back to an item?

  Yes

- Should kerbs, crashes, rough terrain, or high steering increase wear?

  Yes

## Feedback

- How should the player see tyre condition?

  HUD will display, and player might observe speed decline

- Should there be warning sounds/messages for low tyre condition?

  Yes under 30% health

## Pit-Lane Tyre Changes

- A crew player starts by right-clicking a stationary car on a pit-stop mark with a racing jack. The car rises visually and is immobilized until it is lowered; a driver may remain seated.
- Once raised, the technician right-clicks with an empty hand to unscrew and remove the old tyres, right-clicks with the new tyre set to install it, then right-clicks with the jack to lower the car.
- Each physical operation independently takes 6-10 ticks. The jack and tyre item cooldowns, technician action-bar percentage, and driver HUD show progress and the required next operation.
- Correct next inputs during the final two ticks are buffered. Starting earlier interrupts unfinished work and rolls the current operation back by two ticks once per phase; invalid-sequence inputs are rejected without a griefable penalty.
- The new tyre set is reserved when installation starts. Compound, type, wear, and temperatures apply only when installation completes. The removed tyre set retains its remaining life and returns to the technician after lowering, or drops beside the car if it cannot be returned.
- Service state persists across chunk/world reloads, and another technician can take over a waiting operation if the original technician disconnects.
- Any player can deliberately crouch-right-click with an empty hand to perform an emergency jack release. It refunds whichever tyre set is not fitted and lets an empty car be picked up immediately, guaranteeing that no technician UUID or missing tool can deadlock the car.

## Acceptance Criteria

- What is the minimum tyre/rubber loop for the next prototype?

## ERA thermal model

Each tyre has two bulk energy stores. As the wheel turns, sliding contact work
heats the average tread. A locked patch can still scrub and wear, while its
local heat is excluded from the bulk energy budget.
The solver measures lateral work from the opposing force and lateral slip
speed at the wheel, scaled by combined force demand and the extent and growth
of chassis sideslip. Steady loaded cornering can retain substantial adhesion
even at a sizeable wheel slip angle. Bulk tread heating from lateral scrub
is unchanged through 24 kW of modeled work per wheel. Above that, its bulk
contribution rises progressively toward 40 kW as a game approximation for
local flash heating during large slides. The full lateral scrub work still
feeds the tread damage calculations. Longitudinal scrub retains its separate
heat path. [TRT EVO race-tyre thermal model](https://doi.org/10.1177/0954407018808992). It measures longitudinal work from the tire force and wheel
speed mismatch. All ERA compounds put 42% of rolling heat into the tread
and the other 58% into the carcass. This repartitions the same rolling loss.
Rolling losses and carcass flex use wheel rotation limited by road speed, so
lockups and stationary wheelspin contribute through scrub instead of rolling.
Traction's track profile supplies FL, FR, RL and RR pressure by Minecraft
dimension, independently of GP-week stock. The server refreshes it about every
10 seconds and syncs it to the driving client. Cars use 24 psi at the front
and 21 psi at the rear when the track has no profile or when the monitor has
been unavailable for one minute. The grip and resistance references stay at 23 psi front and 21 psi rear, based on [Pirelli's 2025 Bahrain prescription](https://press.pirelli.com/in-bahrain-with-prior-knowledge/).
F1 starting-pressure prescriptions vary by event and tyre type.

Lower pressure relative to the wheel's axle reference raises rolling
resistance and flex heat. Peak grip is at the axle reference, with grip falling
as pressure moves away from it. The physics response saturates at an 8 psi
deviation in either direction.

ERA tread scrub, rolling and flex heat gains are 35% above the original
calibration. Tread scrub heat receives a further 20% gain. Thermal and wear
calculations use measured longitudinal slip and scale lateral slip by 1.3.
The force solver still uses measured slip. Road heat transfer varies with
rolling speed and an estimated footprint area from tyre load and pressure.
The road boundary uses the track's environmental temperature. Brake heat
and direct air cooling retain their existing coefficients.

Loaded flex has a bounded loss per revolution and the carcass sheds more heat
as airflow increases. Newly fitted ERA slicks start at a common 70°C blanket
temperature in both thermal layers, independent of compound.
Friction brake work adds heat through the hub, using delivered brake
force and wheel speed. Engine braking, regenerative braking and clutch
slip dissipate energy elsewhere.

The effective tread capacity is 3.0 kJ/°C and includes rubber beneath the
flash-heated surface. The front and rear carcass capacities
are 15.2 and 18.4 kJ/°C. Heat flows between the layers at an effective
conductance of 80 W/°C, with equal and opposite changes in energy.
Both layers exchange heat with ambient air using shared slick heat-transfer
coefficients. At equal temperature, speed and conditions, all slick compounds
lose the same heat to the air. The tread also exchanges
heat with the road while rolling. ERA uses the track's environment
temperature for both boundaries. Carcass heat capacities use the published
model. The lateral sliding-fraction approximation, heat shares and effective
conductances are estimates for the game's lumped model.
[Optimal Tyre Management of a Formula One Car](https://www.sciencedirect.com/science/article/pii/S2405896320318577)
[TRT EVO thermal model](https://doi.org/10.1177/0954407018808992)

Grip combines compound-specific tread curves with a shared carcass working
range of 95–118°C. For example, the C2 tread works across 105–128°C with its
peak at 112°C. C4 works across 99–124°C with its peak at 106°C and has a
steeper grip drop above its range. These temperatures are game calibrations.
Cold scrub builds graining. Sustained hot scrub builds permanent blistering.
Rear tread wear, graining buildup, and blister formation accumulate at 70% of
their otherwise-calculated rates.
Its threshold uses an estimated temperature below the tread surface, the
midpoint of tread and carcass capped at the tread temperature. A cooler
carcass slows blister formation during a tread temperature spike. The
estimate uses the existing two thermal layers. [Pirelli on blistering](https://press.pirelli.com/the-grand-prix-of-europe-from-a-tyre-point-of-view/).

Softer slicks begin blistering at a lower subsurface temperature. High
tread temperature also accelerates
wear even before much blistering has accumulated.
The cockpit wear percentage estimates permanent condition per tyre by combining
tread wear with a gradual blistering contribution. The number's color tracks
the grip lost to permanent tread wear and blistering.
Pickup builds slowly on track and faster off-track. Rolling on track presses
pickup flat or sheds it with distance. A clean 500 m straight sheds about 90%
of heavy pickup. Contact scrub also sheds pickup. Full pickup reduces grip by
2.5%. A short, low-speed override burnout on dry track removes rear pickup and
still consumes tread. It leaves blistering and wear in place.
[Formula One tyre wear model](https://ifatwww.et.uni-magdeburg.de/ifac2020/media/pdfs/0335.pdf#page=3)

Temperatures and tread condition advance once per tyre per physics tick.
Parked, unoccupied cars cool on a staggered one-second interval. Grip
multipliers are cached across the tick's force substeps.

### ERA rain tyres

The per-wheel ERA solver uses dedicated Intermediate and Full Wet profiles
independent of the slick compound index. At ideal temperature their dry
contact grip is 89% and 78% of peak slick grip respectively. Moisture and
hydroplaning still determine which tyre works best on a given patch. Rolling
resistance is 30% higher for intermediates and 50% higher for full wets than
for slicks. Standing water also adds resistance, with the deepest grooves
reducing that penalty.

Intermediates work at 60–82°C tread and 55–77°C carcass, and fit at 60°C.
Full wets work at 48–65°C tread and 42–62°C carcass, and fit at track ambient.
Grooves raise tread-to-water heat transfer as the water deepens. The full wet
has stronger coupling and generates less internal deformation heat. Water
removes heat through the tread, with the carcass exchanging heat through the
existing conduction term. Cold scrubbing grains both tyres, and hot scrubbing
builds permanent blistering with onset at 87°C for intermediates and 72°C for
full wets. The thresholds and coefficients are game calibrations.
[Pirelli wet tyre construction and water dispersal](https://press.pirelli.com/formula-1-heads-for-montreal-with-its-overtaking-and-changeable-weather/)


Lap telemetry saves per-wheel tread and carcass temperatures to the nearest
degree Celsius, signed lateral slip angle to 0.1°, and whether keyboard
steering tuning was active. It samples at the existing five-tick cadence
and reuses the accepted physics frames, so there is no additional live
game traffic. New CSV rows include the optional tyre columns. The monitor
can export the same samples from an authorized archive replay. The Bahrain
HTML can import either format and compare recorded temperatures and wheel
slip with its heat estimates. Earlier recordings lack these channels.
