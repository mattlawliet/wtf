## State machine logging

All state transitions must use `transition:` prefix with format:
`transition: <name> (<uuid_prefix>) <old_state> → <new_state> from=<context> [key=value ...]`

Filter debug log with: `grep "transition:"`

## Build
`./gradlew build` — verify before considering work done. This runs the
`ShulkerIdentityResolver` unit tests; they are the only automated regression
net in the project, so a failure there is not a formatting problem.

## Key invariants
- UUIDs in CUSTOM_DATA get wiped by server sync packets — never use `hashItemAndComponents` across sync boundary
- Use `fingerprintFromItem` (type+name+container only) for content comparison
- `entry.lastKnown` = true if LK'd by chest/vanished, false if scan-orphaned

## Identity resolution
Container-held boxes resolve through `ShulkerIdentityResolver.resolveChestSlot`
and nothing else. The order (stamp → session ledger → persisted ledger → slot
continuity → content hash) is asserted by `ShulkerIdentityResolverTest`; change
the test and the ladder together or not at all. Do not re-implement a local
subset of it at a new call site — that is what produced the bug history.

Three paths still resolve independently because they see different signals:
`performInventoryScan` (position/transit/recovery), `handleShulkerScreen`
(block-entity uuid + coords), `onShulkerPlaced` (stamp + originating slot).
They are candidates for the same treatment.

## Threading
Mixin entry points reachable from packet handling call `onMainThread()` first.
Every collection in `WTFClient` is unsynchronized.

## Render
Render paths are read-only. If render detects state that needs repairing, set a
flag and let the tick handler fix it — render runs at frame rate, so mutating
there makes the repair rate scale with FPS (see `dedupeOpenContainerStamps`).

## Scenario tests
`xvfb-run -a ./gradlew runClientGameTest` runs `src/gametest`: a real client
against a real dedicated server, no window on the desktop, results in
`build/run/clientGameTest/wtf-scenarios.txt` and per-scenario mod logs beside
it. `WTF_SCENARIOS=<regex>` runs a subset; `WTF_GAMETEST_MODS=run/mods` loads
other mods' jars too. `WTF_FUZZ=1,2,3 WTF_FUZZ_STEPS=100` runs the random-walk
fuzzer instead (build/run/clientGameTest/wtf-fuzz.txt; a failing seed replays
exactly). Anything that changes identity, the ledger or the scan
should come with a scenario that fails before the change.

## Stamps and the server
A click packet hashes predicted stacks; `MultiPlayerGameModeMixin` hashes them
without `wtf:uuid`. Anything that sends a stack's hash or contents to the
server must strip the stamp first, or the server "corrects" it and a fast
second click gets overwritten by the correction.

