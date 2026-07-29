# Changelog

## 2.4.0-proto.1

Prototype branch. Addresses every finding from the 2026-07-27 architectural
diagnostic against 2.3.1. Not deployed anywhere yet — see "Needs in-game
verification" below before treating it as a release.

Built for two targets from separate branches:

| Branch | Minecraft | Fabric API | Jar |
|---|---|---|---|
| `26.2_proto` | 26.2 | 0.153.0+26.2 | `wtf-2.4.0-proto.1_26.2.jar` |
| `master_proto` | 26.1.2 | 0.151.0+26.1.2 | `wtf-2.4.0-proto.1_26.1.2.jar` |

Each also ships a `_debug` variant, which now actually differs from the normal
jar (see Build below).

### Fixed — data loss

- **A corrupt save no longer destroys your marks.** `load()` swallowed every
  exception into a debug-only log, leaving `trackedShulkers` empty; the next
  tick sweep then overwrote the file with `{}`. Loading now falls back to a
  backup, and if nothing parses it blocks saving for the session and says so
  in chat instead of quietly replacing the file.
- **Saves are atomic.** Write to `moods.json.tmp`, rotate the previous save to
  `moods.json.bak`, then move the temp into place. A crash or power loss
  mid-write used to leave a truncated file, which is exactly the input the
  above bug then destroyed.
- **A failed write is reported**, not silently dropped.
- **The `version` field is read.** `SAVE_VERSION` is 16 and `migrate()` gates
  fixups on it; the pre-v15 `firstSeen` backfill now lives there. Previously
  the version was written and never looked at, so any format change had no
  safe path.

### Fixed — cross-world contamination

- **One `resetWorldState()`**, called from both disconnect and load. Twelve
  fields survived a server switch, including `persistedChestLedger` (keyed by
  `"minecraft:overworld:100_64_200"`, which collides freely between servers)
  and `slotLedger` (keyed by bare slot index). Joining a server with no save
  file could apply the previous server's slot→uuid map to matching coordinates.
- **Absolute tick deadlines are cleared too.** `tickCounter` resets to 0 on
  disconnect while `pendingDropEntities` held absolute spawn ticks, so their
  TTL check went negative and never fired — entries lived forever and could
  bind a recycled entity id in the new world to a tracked box.

### Fixed — identity resolution

- **One ladder, in one place.** `ShulkerIdentityResolver.resolveChestSlot` is
  now the only resolution path for container-held boxes: stamp → session slot
  ledger → persisted slot ledger → slot continuity → content hash.
- **The chest-open and chest-close paths disagreed.** Open ran the content-hash
  match *first*; close ran it *last*. Hash is the one signal that drifts (ender
  wipes the stamp on every reopen, server resync perturbs nested NBT), so
  open's ordering let it outrank slot continuity. Close's order won.
- **Render no longer mutates game state.** Stripping duplicate uuid stamps from
  inside the render path made the strip → rescan → re-stamp → strip loop run at
  frame rate. Render flags it; the tick handler repairs it once per tick.
- **Ender-chest detection no longer depends on where the crosshair drifted to.**
  It reads the block recorded at click time instead of `mc.hitResult` at
  screen-init, which is a full round-trip later (~250ms on the usual test
  server). Misdetection wrote ender boxes into a real chest's ledger.
- **Thread guards** on `onEntityRemoved` and `repairSlotUUIDs`. Both are
  reachable from packet handling and both immediately walk unsynchronized
  collections.

### Added — tests

- A test source set and 23 unit tests over `ShulkerIdentityResolver`, run by
  `./gradlew build`. They cover the tiebreak ordering, including that the
  result does not depend on map iteration order — the specific thing that used
  to swap identities between sessions. The project had zero automated tests.

### Fixed — build and packaging

- **The debug jar was a lie.** It shipped a `wtf_debug.flag` resource that no
  code read, so it behaved identically to the normal jar. `debugMode` now reads
  it.
- **`minecraft` dependency is version-specific** (`~26.2` / `~26.1.2`). The old
  `>=26.1.2` floor let the 26.2 build install on 26.1.2 and fail at mixin-apply
  with a stack trace instead of a clean version error.
- Contact URLs point at this repo instead of the Fabric example mod.
- Dropped the template `ExampleMixin`/`ExampleClientMixin` (empty no-ops still
  transforming `Minecraft.run()`) and the now-empty server mixin config.

### Fixed — performance

- `chooseRicherCache` decorates before comparing. It called a gzip decompress
  plus 27 codec parses from *inside a comparator*, on every chest close, screen
  close and place.
- The SHA-256 instance and the fingerprint scratch list are reused instead of
  reallocated per call. A double-chest close ran two full 54-slot passes.
- The left panel clips with `enableScissor` instead of re-rendering every
  section header a second time to hide scroll bleed-through.
- `log()` flushes once per tick instead of once per line.

### Fixed — smaller correctness

- Search box width is clamped; a narrow window or large GUI scale produced a
  negative `EditBox` width.
- The grid screen refreshes once a second instead of showing the snapshot taken
  when it opened, keeping scroll position, collapsed sections and selection.
- The chest close handler registers once per screen instance. `AFTER_INIT`
  fires again on window resize, which stacked a second handler.
- `AFTER_INIT` only scans on container and grid screens, not on the title,
  pause and options screens.
- `openChestPos` is canonicalized on both branches, not just the fallback.
- The `Optional`-vs-`String` `getString` handling is one helper instead of three
  copies whose `.toString()` fallback would have stamped the literal text
  `Optional[...]` on as a uuid.
- `SHULKER_SLOTS` replaces the hardcoded `27`, and an oversized container is
  logged when truncated rather than losing its tail silently.

### Removed

`nextSerial`, a statically dead `orphanUUID` branch, `resolveOrphanedChestSlot`
(no callers), `XaeroCompat.addTemporaryWaypoint` (superseded), vestigial
`scaledX`/`scaledZ`, `parseBlockLoc`, `keyToIndex`, `resetScroll`, an unused
import, a doc comment copied onto the wrong function, and the stale `bin/`
tree. `MAX_TRANSIT_SPARE` was declared but never used, so `transitOrder` grew
unbounded for a whole session and was walked per stack on every scan; it now
bounds the deque.

### Needs in-game verification

Everything above compiles and the unit tests pass, but the identity work only
proves itself against a live server. Before this leaves prototype:

1. Corrupt a `moods.json` by hand and confirm the chat warning appears, marks
   stay hidden, and the file is *not* overwritten.
2. Delete `moods.json` but keep `moods.json.bak`; confirm recovery.
3. Play server A, join server B with no save file, and confirm no marks or
   chest ledger entries carry over.
4. Resize the window with a chest open, then close it — the close handler must
   run once.
5. Ender chest: open it while turning away mid-click, on a high-latency server.
   Contents must not land in a nearby chest's ledger.
6. Two identical unnamed boxes in one chest, across a relog, must not swap.
7. `CHECKLIST.md`'s nine scenarios, which are still the only coverage for the
   inventory-scan, block-open and block-place paths — those three still resolve
   identity independently of the shared ladder.
