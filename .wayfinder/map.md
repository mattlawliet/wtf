---
label: wayfinder:map
title: WTF - every real defect fixed, every potential one triaged
tracker: local-markdown
created: 2026-09-15
branch: 26.2_hardening
---

# WTF - every real defect fixed, every potential one triaged

## Destination

Every **real** defect in WTF fixed and verified, every **potential** one triaged to
fix / accept / defer with a reason, `CHECKLIST.md`'s nine scenarios recorded, and the
resulting build installed in the `26.2-1` instance and played on the boss's servers.

Not a Modrinth release: shipping 2.4.0 to the world is its own effort with its own gates.

**This map carries execution.** Wayfinder's plan-only default is overridden: a ticket ends
with the code changed and built, not with a note describing the change.

## Notes

**Domain.** Fabric **client** mod, MC **26.2**, Kotlin, Loom. Tracks where shulker boxes are
stashed. Repo `~/Projects/vsc/wtf`, branch `26.2_hardening` off `26.2_proto`. Version
`2.4.0-proto.3`. Everything below `2.4.0` is unreleased; `2.3.1` is what is on Modrinth.

**Real vs potential** - the split that orders this whole map:

- **real**: a failure a user can hit today, backed by a repro, a log line, or a code path with
  a concrete failing input that can be named. These get fixed.
- **potential**: a risk with no demonstrated failure - perf costs, ambiguity ceilings, "this
  would break if X". These get **triaged**, not blanket-fixed.

Strict order: the triage ticket is blocked by every real ticket. One exception - if a real fix
rewrites code a potential item lives in, that ticket resolves both and says so, rather than
leaving a known problem in code it just touched.

**Verification bar.** Each fix leaves **one runnable check**: a unit test where the logic is
pure (`./gradlew build` runs them), a dev-client repro otherwise. Simulation is allowed where
staging is impractical - `kill -9` mid-write rather than waiting for a real power cut. The nine
`CHECKLIST.md` scenarios are recorded **once at the end**, as a single gate, not per ticket.

**How the dev loop runs.** Build, launch `./gradlew runClient`, the boss closes the client, fix,
repeat - no asking between rounds. Never build or launch while he is playing the **main
instance**; nothing gets copied into `26.2-1` until the ship ticket says so. The dev client now
starts in verbose, so the log is live from the first tick at
`run/config/wtf/local_26.2/debug.log` (the world id is `local_26.2`, not `local_test`).

**House style.** ponytail (the laziest thing that works; stdlib and existing helpers before new
code) and caveman prose. `AGENTS.md` holds the invariants that outrank style: the `transition:`
log format, `fingerprintFromItem` rather than `hashItemAndComponents` across a sync boundary,
container identity through `ShulkerIdentityResolver.resolveChestSlot` and nothing else, render
paths read-only, mixin entry points off the network thread.

**The one fact under all of it.** `wtf:uuid` is a client-only stamp and the server wipes it on
every resync. (Corrected 2026-09-24: the wipe on every *click* round-trip was ours, not the
server's - see [016](tickets/016-what-the-scenario-harness-found.md). Full resyncs and relogs
still wipe it.) Everything that reads it needs a fallback, and the fallback is the content
fingerprint - which cannot tell two content-identical boxes apart. That ceiling is the source of
most of the potential pile.

**Skills every session should consult:** `grilling` and `domain-modeling` by default.

## Decisions so far

<!-- one line per closed ticket -->

- **[The mod never speaks in a release build](tickets/001-the-mod-never-speaks-in-a-release-build.md):
  three tiers through one printer.** `notify()` (11 sites: marks and refusals) and `warn()`
  (4 sites, data loss - it was never gated in the first place) always print; `trace()` (16 sites
  of state churn) stays debug-only. One `chat()` printer now owns the Private Use Area strip,
  which previously existed only on the `notify()` path. Verified with debug both off and on.

- **[A help text that promises a gesture we refuse to build](tickets/002-a-help-text-that-promises-a-gesture-we-refuse-to-build.md):
  the overlay now lists the three branches the handler has.** Cursor slot in any container
  screen, main hand with no screen open, and the box's own screen being open - which is the
  placed-box path, so the text says so rather than promising one at the crosshair. The honesty
  pass over the rest found three more: `Blur` for a button labelled `Blur BG`, an undocumented
  stack refusal, and cyan claiming "external storage" when it is every `ex-inv` entry, "we lost
  it" included.

- **[The stamp makes identical boxes different items](tickets/011-the-stamp-makes-identical-boxes-different-items.md):
  option 3, accept it.** The stamp is the identity system's primary key - position memory
  rewrites it, eviction splits on it, the toggle reads it - so stamping less is an architectural
  change and needs a replacement key first. Marked boxes do not group under mass-move gestures.
  Four fixes survive the attempt: markers allocated by count, the cursor resolved like any other
  slot, position memory consulted before content, and `allocateMarkers` extracted with tests.

- **[Names carrying invisible characters](tickets/004-names-carrying-invisible-characters.md):
  strip where a name is drawn, never where one is stored.** The Private Use Area characters are in
  the server's own `CUSTOM_NAME`, so sanitising at capture would have changed twelve stored hashes
  and needed a sweep and a re-fingerprint to stay matchable. Raw on both sides of every comparison
  instead, clean on the way to a font - one line, at the single place `entry.name` becomes a
  `Component`, which is also what feeds search, the row sort and the Xaero waypoint.

- **Whether the counting rule goes any further than recovery.**
  [Identical boxes that move together](tickets/010-identical-boxes-that-move-together.md) was
  closed as "keep refusing" and reversed the same day: the ex-inv recovery pass now claims the
  oldest unaccounted record instead of refusing an ambiguous one. The line the first answer drew -
  **guess where the answer is recomputed, refuse where it is recorded** - survives the reversal
  only in part, because recovery records its answer. What actually separates the two cases now is
  **reversibility**: recovery promotes a record that is already marked and already the player's,
  where a wrong pick swaps two boxes nothing can tell apart and the next rename corrects the
  visible half; `fingerprintOwner` mints identity on the click path and is still `singleOrNull`.
  Whether that reasoning holds for the scan's hash match, which still excludes `ex-inv`
  altogether, is not settled.

- **[Record the checklist](tickets/007-record-the-checklist.md): 15 of 16 pass, 1 blocked on root.**
  The map's verification gate, run against a dedicated server and written into `CHECKLIST.md`'s
  tables, which had never had a row filled in. Run out of order - ahead of the triage - and that
  helped: five of the seven potential items are about paths this exercised directly, so the triage
  now has evidence rather than speculation. Five defects found and fixed, six expected log lines
  corrected (one named a `from=` value that does not exist in the mod). **Every failure was in
  what the mod records, never in what it does** - including a screen-lifecycle bug that silently
  stopped every chest close from committing after the first window resize.

- **[The menu index is not the container slot](tickets/013-the-menu-index-is-not-the-container-slot.md):
  the writes were fine, seven reads were not.** Settled by reading one call site:
  `SlotWrapper(inventoryMenu.slots[i], i, x, y)`, so a creative wrapper's `containerSlot` is the
  **menu** index - armor 5..8, main 9..35, hotbar 36..44, offhand 45 - while
  `slot.container === player.inventory` still holds. Main inventory is the same number in both
  spaces, which is the whole symptom: the marker drew on the creative grid and nowhere else. The
  six `slot.index` writes the ticket suspected are all guarded to container slots and correct. The
  reads were not, and one of them **writes**: marking a box in creative's hotbar slot 4 stored
  `offhand` - a valid key naming a different real slot. One helper resolves the true index from
  the stack's identity at all seven sites. Creative support fell out of the fix rather than being
  contorted for.

- **[Triage the potential pile](tickets/006-triage-the-potential-pile.md): two fixes, three
  accepts, two defers.** Done after the checklist rather than before it, against the map's own
  order, and that is why most of it is evidence instead of argument. Two items had gone stale
  under this week's work - `markerCache` no longer exists, and the per-tick hashing it warned
  about now only happens for an open container's own slots. The fingerprint ceiling is accepted
  because item 15 showed the persisted chest ledger carries identity where it matters. Promoted:
  the menu-index/container-slot confusion, which has a reported symptom that fits it, and the
  half of the durability work only a killed process can reach.

- **[Kill the client mid-write](tickets/014-kill-the-client-mid-write.md): newest readable
  first.** `.tmp` -> primary -> `.bak`, an unreadable primary quarantined to `.corrupt` so it is
  never rotated over a good backup. 40 real SIGKILLs of a JVM saving in a loop, the newest
  complete save loaded every time; the old order would have lost it 29 times. fsync untested.

- **[The offhand swap nobody sees](tickets/015-the-offhand-swap-nobody-sees.md): followed from
  the packet.** Worse than written: two marked boxes, one per hand, traded records outright on F.
  The outgoing swap packet is recorded and applied once the server has answered for both hands.

- **[Identical boxes](tickets/010-identical-boxes-that-move-together.md) and
  [one box, two records](tickets/003-one-box-two-records.md): demonstrated, closed.** 3 and 27
  identical boxes through a chest in single ticks keep their identities; hopper, resync-in-chest
  and ender-relog each leave one record per box. No orphan detector.

- **[The inventory mods](tickets/009-the-inventory-mods-he-actually-runs.md): the whole suite
  again beside them.** All pass with itemscroller, malilib, tweakeroo and peek loaded; 0.21 ms
  per mass-move click. Hand restock untested (he has it off).

- **[What the harness found](tickets/016-what-the-scenario-harness-found.md): three defects
  nobody had ticketed.** Click hashes carried the stamp, so the server corrected every click and
  fast clicks left ghost boxes; position memory handed identities to different boxes; dyeing
  kept the old colour. All fixed, each with a scenario that failed first.

- **How "tested" works now.** `src/gametest` drives a real client against a real dedicated
  server in one JVM, under Xvfb, with no one at the keyboard: `xvfb-run -a ./gradlew
  runClientGameTest`, results in `build/run/clientGameTest/wtf-scenarios.txt`. It reads the
  mod's state by reflection, because the save drops unmarked records.

- **[Ship it](tickets/008-ship-it-into-the-instance.md): 2.4.2 released and installed in
  `26.2-1`, saves backed up.** Open only for the played session on haphazarddamage.

## Not yet specified

- **Whatever the checklist run turns up.** Nine scenarios have never been recorded once; the
  first honest run of them is the most likely source of new real defects on this map.
- **Tuning after real play on a populated server.** `mc.haphazarddamage.com` carries twelve
  boxes that all read "Shulker Box" - the exact case the fingerprint fallback cannot resolve.
  Whether the marker and the 0.5 search threshold hold up there is not knowable from the dev
  client.
- **The other inventory mods.** [The inventory mods he actually runs](tickets/009-the-inventory-mods-he-actually-runs.md)
  covers itemscroller, tweakeroo and peek. JEI, bundles-beyond and map-in-slot also touch slots
  and have not been looked at; whether any of them needs its own ticket is not knowable until
  the first three are tested.
- **Messages that should exist and do not.** Classifying the 27 `notify()` sites will show
  whether some state the user ought to be told about has no message at all.

## Out of scope

- **The 26.1.2 line (`master_proto`, 7 commits of its own, missing our 11).** The boss does not
  update 26.1.2 any more, so the port never happens rather than being deferred.
- **Releasing 2.4.0 to Modrinth.** Its own effort: metadata, a version people can downgrade
  from, and a changelog written for strangers rather than for us.
- **Splitting `WTFClient.kt` (~3,800 lines).** The architecture review calls it the real debt and
  it is - but it is refactoring, not a defect, and it would swamp the verification surface of
  every other ticket here.
- **[Search that completes and groups by material](tickets/012-search-that-completes-and-groups-by-material.md).**
  A feature, asked for 2026-09-16 and written up so it does not evaporate: ghost-text completion
  in the search box (`EditBox.setSuggestion` is public, so the widget already draws it) and
  `#ores`-style matching on item tags. Blocked by the ship ticket rather than deferred vaguely -
  this map's destination is defects fixed and the build played, and the search box is the screen
  the checklist is currently exercising.
- **Marking a placed box by looking at it.** The in-game help promises it; we are correcting the
  help instead (see [A help text that promises a gesture we refuse to build](tickets/002-a-help-text-that-promises-a-gesture-we-refuse-to-build.md)).
  Ruled out on a hazard, not on cost: the key would fire at whatever box you happen to face, and
  a stray press near a placed box silently unmarks it.
