# Car Registry and Parc Fermé

**Status** — Proposed design for Openwheel Racing.

Each physical chassis and car part has a persistent identity. The monitor website gives teams access to their garage and R&D records and gives officials the tools to inspect cars, record decisions, and choose which rules the mod enforces. A team can carry a registered car in a backpack and deploy that same car later.

## Registry records

| Record | Stored information |
| --- | --- |
| Chassis | Permanent Car ID, owner, chassis design revision, lifecycle status, and installed Part IDs by slot |
| Part | Permanent Part ID, family, design revision, owner, condition, and custody as a loose, installed, or retired part |
| Design revision | Immutable specification with constructor, platform and slot compatibility, and versioned physical parameters. Many parts can share a revision. |
| Race entry | Event, entrant, driver, race number, nominated Car ID, inspection decisions, and seal history |

The Car ID is issued when the physical chassis is produced and carries into the assembled car. It survives assembly, deployment, packing, ownership transfers, repairs, and component swaps. A replacement chassis has its own Car ID and can be nominated as a substitution for the same entry. Car IDs, Part IDs, and design revision IDs are stable across saves. Race numbers and runtime entity IDs are separate fields.

The shared stock service is authoritative for serialized custody and stock eligibility. Minecraft is authoritative for observed physical condition and installed configuration and reports changes to the shared registry. Items and entities carry identity references. Issue IDs at committed production and make serialized items individually non-stackable. Assembly binds the consumed parts to their installed slots. Replacement transfers the incoming part into the manifest and returns the outgoing part with its own ID and condition. Route these operations through a common server service. Persist recoverable transitions so a retry or restart cannot duplicate a car or part, consume it twice, or leave an item and its custody record in disagreement.

Enroll legacy cars once on a server-side transition. Preserve setup and damage, assign baseline revisions to identifiable hardware, and record unknown prior provenance. Legacy enrollment creates a registry record. Race issuance still requires the team assembly station to verify the car and its fitted hardware.

### Chassis identity and fitted hardware

The chassis is the registerable car identity. A loose chassis and the driveable assembly built around it are two forms of the same stock record. Fitting a replacement chassis changes the assembly's identity to the incoming chassis ID. The removed chassis retains its original ID. A legacy car's existing ID is treated as its chassis ID.

Construction requires separate front and rear wings and racing electronics. Earlier aero kits remain readable in old saves, with no production recipe or assembly role. The assembly records fitted chassis, engine, gearbox, steering, electronics, and both wing IDs. Electronics at rating zero disable onboard 1–9 adjustments, ERS, ABS, traction control, and DRS. Older cars use baseline functioning electronics. Manual shifting, steering, and braking continue to work.

Engine rating scales combustion output. Gearbox rating changes effective transmission ratios. Steering rating changes rack response and centering rates, and chassis rating scales yaw inertia. Stock hardware uses a neutral rating of 100. Per-part ratings are stored for future production and R&D to supply. Existing wing angle and damage behavior continues to apply to each end independently.

## Race car issuance and team manufacturing

The team-bound assembly station is the in-game issuance point for race cars. The station checks the team's manufacturing permissions, confirms that each fitted part came through an accepted production or supply route, and creates the issuance record when it releases the assembled car. The record binds the Car ID, team, Car 1 or Car 2 assignment, and initial fitted Part IDs. Issuance establishes the car's provenance. Officials still control inspection, rule checks, and session admission.

The station consumes the required physical inputs when production or assembly commits. A design published on the monitor becomes available to manufacture after game sync. An eligible part manufactured in-game enters the team inventory with its Part ID and exact design revision. Approved supplied parts can enter the same inventory through a recorded receipt. Ordinary materials and consumables can keep their existing crafting and supply routes. Existing cars can be presented at assembly for supervised enrollment and issuance once their hardware is verified. A packed, already-issued car deploys directly with its existing identity and issuance record.

### Team vault and station configuration

The team vault is an in-game interface to virtual stock held in a shared database. The monitor and team-bound stations use the same stock service for cars, serialized parts, and any tracked materials. Stations hold no persistent stock inventories. A team can check stock, inspect history, reserve or release inventory, and manage restrictions from the website while Minecraft is paused or offline.

A station requests checkout or return against the shared record. Checkout reserves the Car ID or Part ID before Minecraft issues the corresponding item or installs the part. A return accepts the matching checked-out instance, records its condition, and consumes the game item or removes the fitted part before making it available again. Returning a complete car preserves its installed manifest. Reservations, operation IDs, and acknowledgement allow interrupted operations to recover without duplicate checkout or lost items. If the stock service is unavailable, new stock transfers wait for it. Cars already checked out can still be carried and redeployed under their existing ID.

Officials can ban or quarantine specific parts or design revisions, track custody, and review where parts are fitted from the website. A stock restriction takes effect in the shared service immediately under the selected enforcement settings. For checked-out or installed parts, show the last reported game state and mark enforcement as pending until Minecraft acknowledges the change. The mod applies the configured checks when it processes the restriction, for example during a requested fitment or controlled-session admission. The website records which restrictions the game has applied and when.

The monitor remains the management and design interface. Managers configure station bindings, permissions, manufacturing queues, and Car 1 and Car 2 assignments there. Engineers publish part revisions, and authorized editors design and save slot liveries. Website operations on virtual stock commit directly to the shared service. Requests that need an in-game operation show as pending until acknowledged.

Each linked station stores its team ID and station role. Mechanics use it to carry out production and service. The server verifies membership, station binding, Car ID where applicable, and relevant authorization when a job starts and again when it commits. Station breakage or rebinding must preserve reserved inputs and identify jobs that need recovery.

| Station | Team-bound operation |
| --- | --- |
| Assembly and construction | Produce serialized parts from accepted revisions, verify stock and hardware, assemble the chassis, and issue the finished car. Existing assembly entry points should converge on the same server issuance operation. |
| Replacement | Fit eligible parts from team stock, return removed parts with their IDs and condition, and apply configured parc fermé checks and service permissions. |
| Setup | Open an authorized team car, preview adjustments, and commit the setup atomically under the applicable event checks. |
| Livery | Preview and apply the website-saved livery for the assigned car slot. Check team membership and access to the actual car before committing. |

The four stations should reuse the same team and car selection, permissions, and audit model. They can retain distinct layouts for assembly, replacement, setup, and livery work. Use the website for configuration and oversight and the physical workstations for operations on cars and parts.

### Car 1 and Car 2

Car 1 and Car 2 are distinct team assignments. Each has its own assigned Car ID and livery record, with independent website editing and in-game application. Teams can copy a livery as a starting point. Editing Car 1's livery leaves Car 2's livery as saved. A packed car keeps its applied livery and assignment on redeployment.

A team manager can assign a replacement chassis to either slot with an audited reassignment. The chassis keeps its own Car ID. The new chassis can receive the slot's livery through the livery station, and an event nomination changes through the official substitution workflow. Historical inspections and entries retain the Car IDs and livery revisions they recorded.

### Connecting the in-game vault

Set the same OWR_VAULT_TOKEN on the Minecraft server and monitor website processes. Use a privately generated token of 32–128 URL-safe characters. Set OWR_VAULT_ORIGIN on Minecraft to the HTTPS monitor origin, or an HTTP numeric loopback origin for a same-host installation. In **Stocks & Parts**, use **In-game vault access** to assign each player to a team. The block obtains the signed-in player's team totals from the website on open and on refresh. Hold a supported car or part while opening the vault, then select **Deposit held item**. To check out a car, select **Choose car** and pick its registry reference. You can return it and choose a different car at any time. Operators' website receipts remain metadata until a physical item is deposited against that record.

The block stores no stock. The monitor holds the stored item data and the latest transfer receipt for each player. Minecraft saves a pending operation with the player's inventory before contacting the website. If a transfer is interrupted, free an inventory slot if needed and reopen the vault or press **Refresh**. The server retries the same operation. Website holds and team access govern vault availability. Race-car assignment, component quotas, and parc fermé do not restrict physical vault transfers at this stage.

### Website board and delegated authority

A level-4 Minecraft operator initializes the website board. Thereafter the board roster governs website management independently of Minecraft operator status. A board has one to five directors drawn from its members. Directors maintain the roster and designate team stock operators. The monitor displays approval requests in the Board tab and alerts directors with a pending count.

| Authority | Operations |
| --- | --- |
| Board member | Configure tracks, GP publication and GP weeks, set stock quotas and grants, manage stock holds and retirement, manage media, and edit championship drafts. GP deletion becomes a request. |
| Board director | Exercise member actions, change the board and team operator roster, manage account access and driver merges, assign in-game team access, publish championship results and calendars, and delete GP publications or approve or reject requests. |
| Level-4 board director | Verify, replace or revoke the Traction management account. |
| Team stock operator | Register a car, chassis or component for the assigned team and name its model or design revision. The model accompanies the item on checkout and is recorded in its fitted hardware. |
| Verified Traction account | Edit track tyre performance and GP week tyre stock. |
| Vault member | Check out team stock and return existing items. New physical registration is reserved for board members and the team's stock operators. |

Board operators can copy the quotas of another team into a draft or use the component-by-component plus and minus controls. Confirm once to save the entire draft, and use the stock rule history to undo it. A receipt records a model even while Minecraft is offline. Physical stock becomes available for checkout after a deposit.

### Stock quotas and GP allocations

Operators set stock quotas per team and component, including Official stock. A quota of zero means unlimited. Available and held items both count toward the quota. Retired items are excluded. Lowering a quota preserves existing stock and restricts new receipts or restores until the count permits them.

Each website GP week can record a parc fermé state and a list of components permitted to change during the seal. A GP week uses a configured track and seven UTC calendar days starting at 00:00 UTC on the selected date. Same-track weeks cannot overlap. The website activates the week from the date and track alone, independently of public GP publications, timing sessions, or Minecraft race weekends. Officials can start or end the state and edit the list. GP stock grants are allowances per team and component. Tyre grants specify the compound and a number of sets. Setting an allowance to zero revokes it. The website records these settings and grants independently of Minecraft, and live application requires the station integration.

Stock actions show a confirmation before writing. Officials can reverse holds, restore retired records as held when the number and quota allow, and undo the most recent quota, parc fermé, or grant change. Each action and reversal is audited.

### Stock reference codes

The monitor gives new stock receipts a short reference such as `T02-2612-P042`. The sections identify the team at receipt, UTC receipt month in YYMM format, and a three-digit part or car sequence (`P` or `C`). The receipt month reflects when stock was recorded. The permanent registry UUID remains the identity used by physical items and history.

Official (`OFF`) is always available and is the default for new receipts. Operators can add teams throughout the season and accept the next ID, such as `T01`, or assign an unused team number. Team IDs stay tied to stock records independently of display names. Previously issued codes and team labels remain readable.

Each team rotates through 1,000 sequence numbers per item type. Retiring stock removes it from availability and preserves the record. An active record reserves its sequence number. After wraparound, a retired number can be reused in a later month. A full reference code cannot be issued twice. Retirement is an audited operator action. Earlier records without a stock code remain searchable by UUID.

## Packing, travel, and redeployment

1. Packing converts the deployed entity into an item with the same Car ID, installed Part IDs, setup, and condition. Players can store it in a backpack or other supported container.
2. The registry marks the car as packed. The monitor can show its last known state. Exact backpack location may be unavailable. The nomination, inspection record, and any active seal remain attached to the car.
3. Deployment validates the item against the authoritative packed state, restores the same car, and consumes the item when deployment commits. A persisted transition or equivalent mechanism must prevent stale item copies and repeated placement requests from spawning a second car. Conflicting claims are rejected and recorded for review.
4. Packing and deployment alone preserve approval. Actual changes to the inspected configuration follow the event's enforcement settings. Ordinary deployment and admission to a controlled session are separate actions.

## Official control of enforcement

Officials set enforcement per event and per check and can change it during a weekend. Server-backed permissions control who can change settings, issue exceptions, and record decisions.

| Mode | Tool behavior |
| --- | --- |
| Off | Skip the rule check. Registry and custody changes continue to be recorded. |
| Report only | Allow the action and record any discrepancy in the monitor for review. |
| Block | Prevent the action when the check fails, unless an authorized exception applies. |

Checks can cover inspection status, ownership or permission to use a car, required slots, compatibility and eligible revisions, regulated setup changes, parc fermé substitutions, and session admission. Officials can adjust enforcement or approve a specific exception. Record the actor, time, reason, and effective settings. Keep earlier decisions, discrepancies, and snapshots available under their original rules and settings. Officials decide penalties and record them explicitly. Identity integrity, including one physical car per Car ID, applies in every mode.

### Championship roster and GP enforcement

GP car rules apply to all registered championship drivers. The championship roster determines who is covered, using the driver's linked Minecraft account or accounts. Coverage is available before a GP timing session or individual entry exists. A late-created or missing session entry leaves the driver's rule coverage in effect. The active GP and officials' enforcement settings determine which checks apply and when.

Rookies and other drivers outside the championship roster can receive Official creative-inventory cars for ordinary driving and open practice without championship part checks. Apply the roster consistently when the driver changes cars or redeploys a packed car. GP entries still serve timing, nominations, and access to closed sessions. Parc fermé seals remain attached to the specific Car IDs and configurations officials sealed.

### Tyre provider dashboard

Traction is the single tyre provider for all GPs. A Minecraft operator at level 4 verifies one website account for Traction and can replace or revoke that verification. A level-4 operator can verify their own account. Only the verified account can change tyre profiles. The dashboard records four independent cold starting pressures, four wear multipliers, and optional allowed initial blanket temperatures in °C for slicks, intermediates, and wets per configured track. A separate GP week stock form sets permitted counts for C1–C5, I, and W. The track performance form also applies a front/rear lateral grip trim from 97% to 103%, with 100% neutral. The game reads the trim with its track pressure profile, independently of GP weeks. Clicking a compound adds one set to the draft. Confirming the profile saves all changes. GP stock grants separately determine how many sets of each compound a team receives.

When the game integration is available, apply the approved profile to eligible GP tyre sets on fitting or at a declared session boundary. Each wheel starts from its configured cold pressure. At fresh fitment, apply the blanket setting for the fitted tyre type. Use that tyre type’s game default when the field is unset. The tyre model should use pressure relative to its compound and load operating range to derive heat generation, rolling resistance, and grip, with bounded effects and neutral defaults. Apply each wear multiplier once to its wheel's final wear rate. Reuse the fitted compound's existing grip and thermal model. Publish a versioned profile and record which profile was applied to a set. Preserve fitted tyre state across packing and redeployment, and apply profile revisions at a defined boundary so edits cannot silently change a running car.

## Inspection and parc fermé

1. **Nominate.** The team manager submits a Car ID for a race entry. The monitor shows the current manifest, revisions, and setup fields covered by the event's rules.
2. **Inspect.** Officials review the car, applicable checks, and evidence. Record pass, fail, or hold with a reason. An approval binds the inspected configuration to the event's ruleset version. A regulated configuration change makes the prior approval stale, with any admission consequence governed by the configured check.
3. **Seal.** At the configured event phase, capture the nominated Car ID, fitted Part IDs and revisions, and locked setup values. Apply configured checks at server mutation points, including workstation swaps and setup edits, and at admission to controlled sessions. Wear and damage continue during the seal.
4. **Authorize service.** The event defines permitted work. A team can request an exception for a particular car and slot, such as a same-spec wing replacement after damage. An official can approve a scoped, expiring authorization. The workstation consumes a one-use authorization when the work commits. Record the resulting configuration and any required reinspection. Officials can also authorize a chassis substitution for the entry.
5. **Review and release.** Compare inspected, sealed, and post-session configurations. Officials record any rulings or overrides and release the seal at the appropriate event phase. Retain inspection history, seals, and pending authorizations across restarts.

## Monitor and team R&D

- **Team garage and entries** show the team's cars, fitted parts and spares, condition, eligibility, custody history, nominations, and service requests. Physical swaps take place in-game.
- **Team R&D** gives authorized engineers access to their team's design revisions, fitted examples, and related test telemetry. Officials can see revision details needed for compliance. Other teams see only information designated public.
- **Technical inspection** gives authorized staff a queue, configuration comparisons, rule-check results, and controls for decisions, seals, service authorizations, enforcement settings, and rulings.

### Website availability and shared records

The monitor website is the primary interface for managing part specifications and team R&D. Teams can view, edit, and publish designs whenever the website and its data store are available, including while Minecraft is paused, stopped, or disconnected. These actions use the website's own account and team permissions and durable storage. Previously synced test results remain available. Work that needs new in-game evidence or changes physical inventory waits for the game to process it.

The website owns the shared part catalog and published design revisions. The website and mod use the same stable revision IDs and versioned parameter schema. The mod keeps a persistent local copy of validated revisions so fitted hardware remains usable during a website outage or server restart. New revisions show as pending game sync until the mod acknowledges them. Both sides display sync status, and a rejected revision carries a reason. Archived revisions remain available for existing parts and inspection history.

The website displays current virtual stock and checkout records by Part ID, alongside the last reported game installation state. Minecraft remains authoritative for physical changes. Website requests involving game state are clearly marked pending until the server applies them and confirms the result. The server validates permissions and current record versions for those requests. Confirm the monitor's command path and account linking before implementing administrative writes.

### Physics registration

The mod validates each published revision against its supported schema, part family and slot compatibility, and accepted parameter ranges, then registers it as an input to the vehicle profile resolver. The car resolves its effective physics profile from the exact revisions of its fitted hardware, then applies existing setup and condition behavior. Rebuild the profile on load and after a committed hardware change. Carry the effective parameters through the existing physics synchronization path wherever both client and server simulate the car.

For the current design workflow, team stock operators can register a steering or chassis part with a design label and a rating from 75 to 125. Checkout copies the registered rating to the part. Steering ratings scale the rack response and chassis ratings scale yaw inertia. A lower steering rating can soften keyboard turn-in and a higher chassis rating can slow yaw buildup. Stock is 100. Baseline revisions reproduce current physics. Publishing a new revision makes it available for future use after game sync. A physical part retains its published revision throughout its lifetime, so website edits cannot alter the physics of an already fitted part or rewrite inspection history. The team R&D view shows estimated effect ranges and allows engineers to refine them manually using driver feedback. Estimates never change the registered physics parameters. Research nodes use development points and elapsed time, and can lead to setbacks, delayed gains, or dead ends. [Research tree and driver feedback](next-generation-car-development-and-teams.md#research-tree)

## Delivery and validation

1. **Registry and legacy enrollment.** Integrate team-bound issuance, part production and custody, replacement, packing, and deployment. Verify offline website stock management, concurrent checkout, interrupted returns, restriction acknowledgement, station permissions, job recovery, and independent Car 1 and Car 2 livery edits. Verify duplicate claims, interrupted jobs, removed-part condition, and the full drive → pack → backpack → travel or log out → redeploy loop with the same Car ID, fitted Part IDs, and event status.
2. **Monitor and inspections.** Implement team and official access, nomination, inspection decisions, and history. Verify cross-team privacy, permission changes, and requests based on stale records.
3. **Parc fermé.** Implement seals, optional rule checks, admission checks, exceptions, and audit history. Verify all three modes, coverage before a GP session exists, linked championship accounts, unrestricted rookie use in open practice, mid-event changes, restart recovery, one-use authorizations, and redeployment while sealed.
4. **R&D integration.** Implement the website-managed team revision library, shared catalog sync, and baseline profile resolver. Verify website editing and publishing while the game is paused or stopped, reliable sync after reconnect, baseline physics parity, and stable physics for installed parts during website outages and later publications.

[Team and car development proposal](next-generation-car-development-and-teams.md)
