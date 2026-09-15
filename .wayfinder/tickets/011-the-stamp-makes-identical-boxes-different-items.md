---
id: "011"
title: The stamp makes identical boxes different items
type: grilling
status: open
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
