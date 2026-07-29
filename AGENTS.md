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
