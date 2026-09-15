---
id: "005"
title: The anvil leaves the location lying
type: task
status: open
assignee:
blocked_by: []
parent: map
---

## Question

Put a tracked box in an anvil's input slot and the scan records it as gone:

```
transition: Shulker Box (3f8ff1c2) inv → ex-inv from=scan:cleanup lastKnown=false
```

An anvil input is not player inventory, so the inventory sweep sees the box leave and marks it
`ex-inv` - "left your inventory" - with no container to point at. `/wtf` then shows a location
that is a lie while the anvil is open.

**The requirement (grilled 2026-09-15), stated as an outcome:** after the anvil window closes -
**renamed or not, taken out or left inside** - the record's location is accurate. How that is
reached is open:

- **Suppress the cleanup for boxes sitting in the open menu's own slots.** The scan has the menu
  in hand; not declaring a box missing while looking straight at it is the honest version and is
  smaller than a new state. But `ex-inv` on a chest insert is load-bearing elsewhere - the hopper
  recovery path depends on exactly this "vanished while a menu was open" signal.
- **Give it a state of its own.** Honest, and it would also cover crafting grids, furnaces and
  the grindstone. Costs a state in every `when` that switches on `state`, plus a save migration.
- **Leave it and fix only the close path**, which is all the requirement literally demands.

Cases the answer has to survive, all with the box in the input slot:

- Close the anvil without renaming, box still in the slot - **vanilla returns it to the
  inventory with no click event**, so nothing in the click ledger sees the move.
- Close after renaming, result taken to the cursor.
- The anvil **breaks** as the result is taken (it is on a durability timer) - the screen closes
  because the block died.
- Two content-identical boxes, one in the anvil: the fingerprint cannot separate them.

## Settle

Every case above ends with `/wtf` naming where the box actually is, demonstrated in the dev
client, with one check left behind.

## Found 2026-09-15: the same lie without an anvil

Picking a tracked box up onto the **cursor with a chest open** produced it too, twice out of two
in one session:

```
click: hotbar:2 > cursor asflkj box (36a2b9a8)
transition: asflkj box (36a2b9a8) inv → ex-inv from=scan:cleanup lastKnown=false
```

`performInventoryScan` read `inventoryMenu.carried`. `carried` belongs to whichever menu is
**open**, and `inventoryMenu.carried` is empty for as long as a chest screen is up - so the box
on the cursor was invisible to the scan, and step 4's cleanup demoted the entry it could not
find. Putting the box down undid it through `scan:ex_inv_recovery`, which is why it left no
wreckage and had never been noticed.

Fixed by reading `player.containerMenu.carried` instead; with no container open the two are the
same object, so nothing else moves. Not yet demonstrated in the dev client.

This does not close the ticket. It narrows it: the cleanup pass is blind to stacks that are not
in an inventory slot, and an anvil input is still one of those. It also shows the cost of the
first option in the fork above - "suppress the cleanup for slots of the open menu" would have
covered the anvil and still missed the cursor, since the cursor is not a slot of any menu.
