---
id: "016"
title: What the scenario harness found
type: task
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

The client gametests (`src/gametest`, `xvfb-run -a ./gradlew runClientGameTest`) were written
to demonstrate 003, 010, 014 and 015 without anyone at the keyboard. Three defects nobody had
ticketed fell out of writing them. Recorded here so they are not only in commit messages.

## 1. The stamp wipe on every click round-trip was ours

A click packet carries a `HashedStack` for each slot the client predicts it changed, and for
the cursor. Hashed with our client-only stamp, none of them ever matched the server's stack, so
the server corrected every one - which is exactly the "server wipes the stamp on every click
round-trip" this map treats as a fact of life. It is not the server's doing.

It also caused a real desync: a correction that arrives after the **next** click has already
been predicted overwrites it. Two clicks inside one round trip - itemscroller, or anyone fast on
a laggy server - left a ghost box on the cursor, and the click ledger followed the ghost (in the
dye scenario it logged the box moving to the slot the dye was picked up from). Plain stone,
clicked the same way, was always clean; the stamped box ghosted every time.

**Fix:** `MultiPlayerGameModeMixin` hands `HashedStack.create` the stack without the stamp, so
the prediction agrees with the server and there is nothing to correct. Across the whole suite,
stamp repairs (`restamped`) dropped from 41 to 9; what remains is full resyncs and relogs,
which do come from the server.

## 2. Position memory handed an identity to a different box

Pass 0 trusts "entry X is at hotbar:1" outright. A marked box that leaves by a path no click
sees (a plugin, `/clear`, a kit) keeps its `inv` record through cleanup's one-second grace, and
a new box landing in that slot inside it took the old uuid, the mark, and had the old record's
contentHash rewritten to its own. Found because the next scenario's fresh box came up already
marked, and the keybind then unmarked it.

**Fix:** pass 0 needs the same item type and the same contents or name before it overrides.
Type, name and contents are what the server sends, so a resync cannot break the check.

## 3. Dyeing a marked box kept the record but not the colour

The ledger carried the uuid through the crafting grid (one source, one destination), but the
record kept `type = minecraft:shulker_box`, so the grid drew the old colour and every type check
in the scan's fallbacks would refuse the real box after the next stamp loss. `adoptRename` now
follows a change of item type as well as of name.

## 4. Twins in a chest (reported from the dev client, 2026-09-24)

Two unnamed pink boxes with the same contents in a chest; mark one and **both** showed the
icon. Three separate faults, all reproduced by the scenario "twins in a chest" before fixing:

- **Chest markers were decided per stack by content.** Any marked record with the same
  fingerprint lit every look-alike. Now the same counting rule the inventory already used: a
  slot the chest ledger or a stamp can identify answers for itself, once per identity; the rest
  get one marker per marked record still owed.
- **The click ledger's content fallback handed out the marked identity.** The unmarked twin had
  no record, so `fingerprintOwner` found exactly one owner - the marked box - and picking the
  twin up carried that identity away while the duplicate eviction stripped the real box. The
  fallback now refuses an identity whose box is visibly elsewhere in the open menu.
- **Chest seeding went slot by slot.** An earlier slot's content match claimed the record the
  persisted ledger had pinned to a later slot. Pinned slots are seeded first.

## 5. A hopper, identical twins, and a fingerprint without counts (dev client, 2026-09-24)

A marked pink box dropped into a chest over a hopper showed marked in the chest below, but
taking it out gave no mark and no "retrieved". Reproduced as "hopper: marked twin lands in a
fuller chest". Three faults:

- **Slot numbers were compared across containers.** The resolver's slot rule excluded any
  record pinned to a different slot number - of any container - so the marked record (slot 20
  of the home chest) was refused by slot 3 of the bottom chest. Its twin, slot continuity, also
  matched slot N of one chest to slot N of any other. Both now apply inside one container only
  (`ShulkerIdentityResolver.inContainer`).
- **"ex-inv" means two things.** It is a box that vanished and a box sitting in a chest the mod
  has seen. The resolver and the scan's recovery pass both claimed the oldest, which was the
  unmarked twin still in the home chest. A record seen sitting in another container is now the
  last resort; a vanished one is preferred.
- **The fingerprint had no item counts.** A box of 5 stone and one of 20 were the same box to
  every content match; the full suite showed a new box claiming a marked record from another
  chest that way. Counts are in the fingerprint now; save v18 re-fingerprints every saved
  record from its cached contents (tested by rewriting a save as v17 with a stale hash).

## 6. Marked in hand, twin in a chest, and itemscroller's alt-move (dev client, 2026-09-24)

Alt-moving an unmarked box between a chest and the inventory sometimes carried its marked twin
along and sometimes did not. itemscroller groups stacks with `isSameItemSameComponents`, and
the stamp is a component - so two twins are "the same" exactly when neither wears a stamp.

- **Opening a chest resends the inventory without stamps**, and the scan that puts them back
  was throttled up to two seconds. Every container packet now schedules the scan for the end
  of the same tick; packets are handled before the tick and clicks after the frame, so the
  stamps are back before the next click.
- **In that window the chest's seeding gave the unmarked twin the marked identity**, because
  the marked box's stamp was gone and the stamp was the only thing excluding it. After that
  the scan and the duplicate eviction stripped each other's stamp every scan - 97 strips in
  five seconds in the scenario, ~40 in his log. Records in the inventory are now off-limits
  to chest seeding.

Scenario "marked in hand, twin in chest": failed on all four checks before, passes after.
(Stamp repairs across the suite rose again, 9 -> 41, because they now happen immediately after
every container packet instead of whenever the throttled scan came round. Duplicate-stamp
strips across the suite: 0.)

## 7. Marked box in, untracked twin out (same session)

The other direction of 6: the marked box clicked into the chest keeps its "inv" record until the
chest closes, and an identical twin with no record taken out of it was matched by content to
that record - though the click ledger knew the real box sat in the chest. 107 duplicate-stamp
strips in the scenario, 25 in his log; the mark ended on the twin. The scan's content matches
(transit, hash, name, recovery) now skip identities the ledger holds in the open container.
Scenario "marked box in, untracked twin out". Suite-wide duplicate-stamp strips: 0.

## 8. The random-walk fuzzer and what it found (2026-09-24)

`WTF_FUZZ=<seeds> WTF_FUZZ_STEPS=<n> xvfb-run -a ./gradlew runClientGameTest` walks seven
boxes - distinct, unnamed twins, named twins - through every place a box may go (inventory,
offhand, 2x2 grid, chest, double chest, trapped chest, barrel, ender chest, furnace, dispenser,
dropper, a hopper between two chests, a chest minecart, placed, dropped, an item frame, a
decorated pot, crafting table and anvil) with shift-clicks, carries, number-key and offhand
swaps, F, placing, breaking, Q, hopper transfers, dispenser and dropper firing, marking and
relogs - clicks inside one screen sometimes in the same tick. After every step the server's own
record of where each box is gets held against the mod's records, markers and log.

Found and fixed, each with a scenario that failed first:

- **2x2 grid round trip minted a second record** - the player's own menu never closes, so its
  ledger kept the box's record out of the scan's reach (introduced by fix 7).
- **Placing a box hashed the empty client-side block**, giving the record an empty box's hash.
- **A twin arriving in the inventory took a PLACED box's identity** once that hash was right.
- **One dropped entity processed twice**, flipping an identical twin in hand to "item".
- **Close handler handed a box the ledger had already identified to another twin's record.**
- **After a relog the marked twin on the ground lost its mark to the one in the hotbar** -
  entity ids do not survive a relog; the vanish check took any look-alike as proof of pickup.
- **canonicalChestPos paired a chest with ANY neighbouring chest** - two singles were one chest,
  and in a wall of doubles a half paired with the neighbouring double's half.
- **Slot continuity ignored contents** - an unnamed record latched onto whatever box filled its
  ender slot after a change the mod did not see.
- **A box back from the grid gave its mark to a stale look-alike record.**

Not the mod's: a click the server refuses, landing as the screen closes, leaves vanilla's own
client showing a ghost stack (the correction is addressed to a menu that no longer exists).
Measured with plain stone the mod never touches: 3 of 12 fast click-and-close rounds. The fuzzer
sets such inventory desyncs aside.

Known limits it reports rather than fails: a record left where a box was before a move the mod
cannot see (hopper, dispenser, dropper, item frame, pot, minecart) until the box is next seen.

## Settle

Each has a scenario that failed before its fix and passes after: "two clicks inside one round
trip leave no ghost", "a different box lands in a remembered slot", "dye a marked box in a
crafting table".
