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
