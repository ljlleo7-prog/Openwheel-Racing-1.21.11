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
even at a sizeable wheel slip angle. It measures longitudinal work from the tire force and wheel
speed mismatch. An estimated 36–44% of rolling heat goes into the tread,
increasing from C1 to C5. The remainder heats the carcass alongside loaded
flex. The partition represents a small difference in where the rubber
dissipates energy. Total rolling losses use the same law across the slicks.
Rolling losses and carcass flex use wheel rotation limited by road speed, so
lockups and stationary wheelspin contribute through scrub instead of rolling.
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
Cold scrub builds graining. Sustained hot scrub builds permanent blistering,
especially with a large temperature gradient. Blistering begins at a lower
tread temperature on softer slicks. High tread temperature also accelerates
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
