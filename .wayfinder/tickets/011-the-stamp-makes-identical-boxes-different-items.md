---
id: "011"
title: The stamp makes identical boxes different items
type: grilling
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

Alt-clicking three identical shulker boxes moves **one**. Vanilla and every other item moves all
three. Demonstrated 2026-09-15; the cause is proven from the jars, and it is ours.

malilib's `InventoryUtils` compares stacks with **`ItemStack.isSameItemSameComponents`**. That
compares the whole component patch, `custom_data` included - which is where WTF writes
`wtf:uuid`. Every tracked box carries a **unique** stamp, so three physically identical boxes are
three different items to anything that asks "are these the same". itemscroller's move-matching
therefore matches exactly one box: the one under the cursor.

This is not an itemscroller bug and it is not limited to itemscroller. Anything doing client-side
component equality sees it: JEI's recipe transfer, tweakeroo's hand restock, sorting mods, and
vanilla's own double-click-to-gather. The server is unaffected - the stamp is client-only - so it
is purely a client-side lie about item identity, told by us.

**The fork:**

1. **Stamp only marked boxes.** Today `scan:new` stamps *every* shulker it discovers: 13 tracked
   entries on this world, 9 of them marked. Unmarked boxes would go back to grouping normally,
   which is most of the boxes in a normal inventory. Marked boxes stay un-matchable - arguably
   acceptable, since those are the ones the player wants told apart. Cheapest, and it shrinks the
   blast radius without changing how identity works.
2. **Stop stamping entirely**, identifying by slot ledger + content fingerprint + position
   memory, all of which already exist and already carry the load whenever the server wipes the
   stamp - which it does on every resync. Fixes every interference at once, and removes the whole
   class of "the stamp was gone so nothing resolved" bug this map keeps finding. Costs the fast
   path, and makes [Identical boxes that move together](010-identical-boxes-that-move-together.md)
   strictly harder: with no stamp, identical boxes are separable only by where they sit.
3. **Accept it and document it**, on the grounds that a marked box is *meant* to be distinct.

Open inside that:

- **What unmarked tracking is actually for.** If an unmarked box needs no identity until the
  moment it is marked, option 1 costs nothing at all. If the history matters (a box discovered in
  a chest last week, marked today, expected to remember where it has been), it does.
- **Whether the two mass-move cases can be separated**: it is fine for `isSameItemSameComponents`
  to say "different" when the player is looking at the boxes, and harmful when a mod is deciding
  what to sweep. Nothing in the API distinguishes those, which is what makes this a fork rather
  than a patch.
- **Interaction with 010.** These two pull in opposite directions: stamping less makes bulk moves
  of identical boxes harder to track, stamping more makes them harder to *move*. They should be
  decided together.

## Settle

A decision on how much the mod is allowed to alter the items it tracks, and - if the answer is
"less" - identical unmarked boxes moving together again in the dev client.

## Decision 2026-09-15: option 1, enforced at the chokepoint

Only marked boxes carry a stamp. `injectItemUUID` refuses to write one for an entry that is not
`happy` and **strips** whatever it finds instead, so boxes stamped by earlier versions heal the
first time a scan touches them. The slot keybind applies or removes the stamp after `happy` has
flipped, so unmarking returns a box to the matchable pool. Enforced in the one function rather
than at the twenty call sites.

### Test plan

Setup, pasted into chat:

```
/give @s minecraft:lime_shulker_box 3
/give @s minecraft:purple_shulker_box[minecraft:container=[{slot:0,item:{id:"minecraft:cobblestone",count:16}}]] 3
```

| # | Do | Expect |
|---|---|---|
| 1 | Alt-click the three **empty lime** boxes into a chest | all three move (before: one) |
| 2 | Alt-click the three **filled purple** boxes into a chest | all three move |
| 3 | Mark **one** purple box, alt-click the group again | the two unmarked move, the marked one stays - the tradeoff, made visible |
| 4 | Unmark it, alt-click again | all three move again - the strip works |
| 5 | Marked box: into a chest, close, reopen, take it out | marker follows, list location correct |
| 6 | Marked box: rename in an anvil | one record, new name, marker intact |
| 7 | Relog with a marked box and two unmarked twins in the inventory | marker on the right box only |

Churn check afterwards: `scan: new shulker discovered` should not keep appearing for boxes that
have been sitting still, and `trackedShulkers=` should not climb every scan.

## Outcome 2026-09-15: option 1 tried, reverted the same morning

Stamping only marked boxes was implemented, tested in the dev client against
itemscroller, and **reverted**. It worked for the thing it was aimed at - three identical
unmarked boxes moved together again - and broke three others, each one a place that had been
leaning on the stamp without saying so:

1. **The marker appeared on all three boxes.** With no stamp on the twins, the marker's
   fingerprint fallback answered "does any marked entry have this hash", which is true for every
   identical box.
2. **Marking a twin minted a second entry.** `ensureItemUUID` on an unstamped stack generates a
   fresh uuid, so the keybind created a new marked record beside the one that already owned that
   slot - marking looked like it did nothing and unmarking took several presses, each toggling a
   different duplicate. The session ended with **28 tracked entries and 17 marked**, from a
   starting 9.
3. **Position memory looped forever.** Pass 0 writes the uuid it remembers for a slot; the guard
   stripped instead of writing; the stamp still did not match; it retried every scan. **284
   rewrites in one session**, and a marker that faded out whenever the stripped stack was the
   marked one.

The lesson is the ticket's real answer: **the stamp is the primary key of the whole identity
system**, not a convenience on top of it. Position memory rewrites it, duplicate eviction splits
on it, the toggle reads it, the ledger re-applies it. Removing it from most boxes is an
architectural change, not a flag.

**Landed as option 3 for now: accept the limitation.** Marked boxes do not group with their
identical twins under mass-move gestures. The two fixes the attempt produced were kept, because
both are right whether or not boxes are stamped:

- a stack in the player's inventory shows the marker only when a marked entry says it is in the
  inventory **at that slot** - content is not identity, and the old content-only rule lit up
  twins whenever the marked box was in a chest;
- the keybind adopts the entry already recorded at a slot instead of minting a new uuid when the
  stack has no stamp, which is what happens whenever the server has wiped one.

If this is revisited, the order is inverted: give the identity system a key that does not live on
the item **first** (the ledger and position memory are most of one already), and only then stop
stamping.

## Closed 2026-09-15: the accepted limitation, plus the three fixes it forced

Option 3 stands: every box carries a stamp, and a marked box therefore does not group with its
identical twins under a mass-move gesture. Revisiting it needs a key that does not live on the
item, built **first**.

What the attempt and its revert left behind, all four verified or tested:

- markers **allocated by count** rather than decided per stack, so one marked entry lights one
  box instead of every twin (`ae51358`);
- the cursor resolved through the same passes as an inventory slot, which is how it got both the
  empty-box guard it was missing and a way to be reached when it was the only unstamped stack;
- **position memory first**: an entry that remembers being in the inventory at a slot owns the
  stack sitting there, before any content counting. Demonstrated in the dev client - closing and
  reopening a chest no longer flashes the marker onto a twin on the way back;
- `allocateMarkers` extracted free of Minecraft types, with `MarkerAllocationTest` (12 cases).
