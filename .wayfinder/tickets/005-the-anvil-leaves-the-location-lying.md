---
id: "005"
title: The anvil leaves the location lying
type: task
status: closed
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

## 2026-09-17: the cursor half demonstrated, the anvil half reproduced and fixed

**The cursor fix is no longer undemonstrated.** Dev client, box picked up from a chest onto the
cursor and held there across ~140 log lines with the chest screen still open:

```
click: container slot 15 > cursor 1159159 (6e1a200c)
click: cursor > inv:6 1159159 (6e1a200c)
```

No `scan:cleanup` between them. Reading `player.containerMenu.carried` is what makes that true.

**The anvil half reproduced exactly as written**, and it reaches disk:

```
click: cursor > container slot 1                                  ← anvil input
transition: 1159159 (6e1a200c) inv → ex-inv from=scan:cleanup lastKnown=false
save: tracked_shulkers=10, cachedContents=10 (905B)
transition: 1159159 (6e1a200c) ex-inv → inv from=ledger:click     ← undone on the way out
```

**What the fork turned out not to need.** The ticket's first option - suppress the cleanup for
slots of the open menu - was the right shape after all, because the thing that made it look
dangerous is not true of an anvil. `handleChestScreen` logs nothing for one: an anvil has no
container block entity, so `openChestPos` stays null and `handleChestClosed` commits nothing.
That is the discriminator, and it is state the mod already computes - no `MenuType` allowlist, no
new state. For a chest or an ender chest the vanish **is** the signal and the hopper recovery path
is built on it; both have a resolved position, so neither is touched.

```kotlin
if (entry.uuid in workbenchUUIDs || entry.contentHash in workbenchHashes) {
    log("scan: ... held in an open menu's own slots, not demoted")
    continue
}
```

Boxes in the open menu's own slots are collected only when `openChestPos == null &&
!openChestIsEnderChest`. The hash is a fallback because an anvil hands back a **server-built
stack**, so the stamp is precisely what may have just been wiped; being lenient there costs at
worst a twin also not being demoted.

Deliberately **not** added to `inventoryShulkers`: a workbench slot has no inventory key, and
inventing one writes another location that is not a place. The entry holds the slot it came from,
which is true again seconds later - vanilla returns anvil inputs to the inventory on close.

**Still open: the repro has not been run.** `./gradlew build` green. Pending in the dev client:

- box into the anvil input → no `inv → ex-inv from=scan:cleanup`, one `not demoted` line instead;
- close the anvil with the box **still inside** → it returns to the inventory, next scan finds it
  at a real slot (the ticket's stated outcome, the "left inside" branch);
- contrast, must still hold: box into a real chest → `ex-inv` exactly as before.

## Closed 2026-09-24: shipped in 2.4.1

The repro above was run on 2026-09-17 and the fix narrowed to `ItemCombinerMenu` before release -
see commit `86d2c9f`. This ticket had simply never been flipped. No further change.
