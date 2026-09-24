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

## Settle

Each has a scenario that failed before its fix and passes after: "two clicks inside one round
trip leave no ghost", "a different box lands in a remembered slot", "dye a marked box in a
crafting table".
