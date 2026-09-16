---
id: "006"
title: Triage the potential pile
type: grilling
status: closed
assignee:
blocked_by: ["001", "002", "003", "004", "005"]
parent: map
---

## Question

Seven risks with no demonstrated failure. Each gets **fix / accept / defer** and a one-line
reason; only the "fix" ones become tickets. Blanket-fixing a potential pile has no bottom, which
is why this is one ticket and not seven.

1. **The fingerprint cannot separate two content-identical boxes.** Now load-bearing in three
   places: the marker cache, the click ledger (`fingerprintOwner`, which returns null on
   ambiguity by design), and the scan's hash match. Worst case is a marker on an unmarked twin,
   or a rename adopted by the wrong record. `mc.haphazarddamage.com` has twelve boxes that all
   read "Shulker Box", so this is not hypothetical there - it is just not *demonstrated*.
2. **`save()` clears both marker caches**, so every save re-fingerprints every shulker in the
   inventory on the next tick. Saves fire on chest close, on every transition, on every toggle.
   Correct, possibly wasteful.
3. **`refreshMarkerCache` runs every tick**: ~41 `hashItemAndComponents` calls plus SHA-256 for
   any slot whose contents changed. Never measured.
4. **`entry.slotIndex = slot.index` at four sites** relies on container slots being added to the
   menu before player-inventory slots. True for every vanilla container - and it is exactly the
   `Slot.index`-is-the-menu-index confusion that put markers on empty slots.
5. **Three identity paths still resolve independently** of `ShulkerIdentityResolver` -
   `performInventoryScan`, `handleShulkerScreen`, `onShulkerPlaced`. `AGENTS.md` flags them as
   candidates for the same treatment; the bug history says divergent ladders are how identities
   got swapped in the first place.
6. **The durability work has never been exercised.** proto.2 added an fsync before the rename, a
   directory sync after it, a refusal to rotate a zero-length file into `.bak`, and `.tmp` as a
   last-resort recovery source. No interrupted write has ever been staged against any of it.
   `kill -9` mid-save is cheap.
7. **`WTFClient.kt` at ~3,800 lines.** Already ruled out of scope on the map; listed so the
   triage records *why* rather than leaving it looking overlooked.

Judge each against the same bar the map uses: is there a user-visible failure, and what would it
cost to leave it.

## Settle

Seven verdicts with reasons, recorded on this ticket; a fix ticket for each "fix", wired to block
[Record the checklist](007-record-the-checklist.md).

## Triage 2026-09-16

Done **after** [Record the checklist](007-record-the-checklist.md) rather than before it, which is
the opposite of the map's order and was the right call: five of these seven are about identity
paths that run exercised directly, so most of what follows is evidence rather than argument.

### 1. The fingerprint cannot separate two content-identical boxes — **ACCEPT**

Policy settled in [Identical boxes that move together](010-identical-boxes-that-move-together.md),
reversed from "refuse" to "claim by count" on 2026-09-15, and checklist scenario 9 then
demonstrated the cost live: the ex-inv record claimed the identical box in hand and the original,
still in a chest, came back as a new entry. Count right, which record sits on which box arbitrary.

What changed the verdict from "worrying" to "accept" is checklist item 15: two unnamed boxes with
identical contents, across a relog, and the mark came back on the right one - because the
**persisted chest ledger** carried it when no stamp and no fingerprint could. The ceiling is real
but it is bounded to boxes that are loose and identical at the same moment.

### 2. `save()` clears both marker caches — **ACCEPT**, and the item was half-stale

`markerCache` no longer exists; `ae51358` deleted it when the inventory path stopped hashing.
Only `markerMenuCache` remains, keyed by `hashItemAndComponents` per visible container slot, so a
clear costs one re-hash per slot of an open container - not "every shulker in the inventory".
No demonstrated failure, and the blast radius is a fraction of what this item was written about.

### 3. `refreshMarkerCache` runs every tick — **ACCEPT**, still unmeasured, materially cheaper

The described cost (~41 `hashItemAndComponents` plus SHA-256 per changed slot) is no longer what
the code does. A stamped inventory stack is a map lookup, and pass A resolves remembered slots
with no fingerprint at all. Only the open-container half still hashes per tick. Nobody has
profiled a frame, and that stays true - accepted on the grounds that the cost went down rather
than that it was measured.

### 4. `entry.slotIndex = slot.index` at four (now six) sites — **FIX**

The only one promoted. `Slot.index` is the MENU index and `containerSlot` is the container's own,
and this is exactly the confusion that put markers on empty slots before. There is now a
**user-visible symptom that fits**: the marker does not render in the creative inventory, where
vanilla wraps inventory slots in `CreativeModeInventoryScreen$SlotWrapper` and the wrapper's
slot index is not the inventory index. Unconfirmed, but it is a reported bug with a matching
mechanism, which is more than the other six have.
→ [The menu index is not the container slot](013-the-menu-index-is-not-the-container-slot.md)

### 5. Three identity paths resolve outside `ShulkerIdentityResolver` — **DEFER**

`performInventoryScan`, `handleShulkerScreen` and `onShulkerPlaced`. The checklist exercised all
three - scenarios 1 and 2 are the place and break paths, 4 through 9 are the scan - and they
passed. Converging them is refactoring, which the map rules out for the same reason it rules out
splitting `WTFClient.kt`: it would swamp the verification surface of everything else. Deferred
with the divergence acknowledged, not denied.

### 6. The durability work has never been exercised — **FIX**, partly done already

Checklist items 10 and 11 exercised two rungs for the first time: a corrupt primary with a good
`.bak` recovers, and a corrupt primary *and* `.bak` blocks saves, warns with the file path, and
leaves both files byte-identical (md5 verified, zero save attempts). What remains untested is the
`.tmp` salvage rung, the fsync-before-rename, the directory sync, and the refusal to rotate a
zero-length file into `.bak` - all the parts that only a killed process exercises.
→ [Kill the client mid-write](014-kill-the-client-mid-write.md)

### 7. `WTFClient.kt` at ~3,800 lines — **DEFER**, recorded so it is not mistaken for oversight

Already out of scope on the map. The reason is worth stating once: it is the real debt, and this
week is the argument for *not* doing it yet - six defects were found in that file by testing its
behaviour, and a refactor mid-hunt would have made every one of them harder to attribute.

**Two fixes promoted, three accepted, two deferred.** Both fix tickets block
[Ship it into the instance](008-ship-it-into-the-instance.md) only in the sense that they should
be judged before a Modrinth release; neither blocks play on the boss's own instance, which is
already running 2.4.0.
