---
id: "013"
title: The menu index is not the container slot
type: task
status: closed
assignee:
blocked_by: []
parent: map
---

## Question

Promoted from [Triage the potential pile](006-triage-the-potential-pile.md), item 4 - the only one
of the seven with a user-visible symptom attached.

`Slot.index` is the slot's position in the **menu**; `Slot.containerSlot` is its position in the
**container**. They agree for the container half of a vanilla chest and diverge everywhere else,
which is why `refreshMarkerCache` carries a comment saying so - the same physical inventory slot
is 30 in the inventory screen, 57 with a chest open and 84 with a large chest.

`slotIndex` is written from `slot.index` at six sites (`WTFClient.kt` 1049, 1167, 1193, 1241,
4085, 4100). For a vanilla chest that is correct, because container slots are added to the menu
first, so index and containerSlot coincide for exactly the slots this cares about. The item is
open because *"vanilla adds them in that order"* is an assumption nothing checks.

**The symptom that promoted it:** the marker does not render in the creative inventory. Reported
2026-09-16. What is established:

- the tooltip mixin does fire there - `CreativeModeInventoryScreen` does not override
  `extractTooltip`;
- creative wraps inventory slots in `CreativeModeInventoryScreen$SlotWrapper`, whose constructor
  passes `slot.container` through unchanged, so `slot.container === player.inventory` holds and
  the player-slot branch of `renderHappyMarkers` is taken;
- that branch looks up `isPlayerSlotMarked(slot.containerSlot)`, and the wrapper's `containerSlot`
  is whatever `ItemPickerMenu` handed the constructor - which is the part nobody has read.

So the mechanism fits the symptom exactly, and one look at the call site settles it.

Open inside that:

- **Whether the six `slotIndex` writes are actually wrong anywhere**, or only unguarded. A wrong
  `slotIndex` is not cosmetic: it feeds the resolver's slot-continuity tiebreak and renders as
  "Ender Chest · Slot N", so a menu index stored there is a position the box never had.
- **Whether the fix is per-site or one helper.** `containerSlot` is right for player inventory and
  `index` is right for a chest's own slots; a helper that picks correctly needs to know which
  space the caller means, which may be clearer written out than abstracted.
- **Whether creative is worth supporting at all.** Marks render in survival and in every container
  screen; creative is where you go to get items, not to find them. Cheap if it falls out of the
  fix, not worth contorting for.

## Settle

Either a demonstrated wrong `slotIndex` with the site named, or evidence that all six are correct
for the menus they run in - and the creative marker either rendering or written down as declined,
with the reason.

## Closed 2026-09-17: the six writes are fine, the reads were not

Read the call site the ticket said would settle it. In `CreativeModeInventoryScreen`:

```
SlotWrapper(Slot target, int slot, int x, int y) { super(target.container, slot, x, y); }
```

and the only construction of one, in the inventory-tab rebuild, passes the **loop variable**:

```
520: new SlotWrapper
524:   aload_3 .slots        // inventoryMenu.slots
528:   iload 4               // i
542:   invokespecial SlotWrapper.<init>(Slot;III)
```

So `containerSlot` on a creative wrapper is the **`InventoryMenu` menu index**, not the
inventory index: armor `5..8`, main `9..35`, hotbar `36..44`, offhand `45`. `target.container`
passes through unchanged, so `slot.container === player.inventory` holds and every
player-inventory branch is taken with a number from the wrong space.

**Main inventory 9..35 is the same number in both spaces.** That is the whole symptom: in
creative the marker rendered on the main grid and nowhere else. It was never "creative is
unsupported" - it was three of the four ranges being off by 36, 5, or reversed.

**The six `slot.index` writes are correct.** All six run under an explicit
`slot.container != player.inventory` guard (1049, 1167, 1193, 1241 inside the chest scan loops;
4085 and 4100 behind `isExternal`), so they only ever see a container's own slots - and every
vanilla container menu adds those before the player's, which is what makes `index` and
`containerSlot` agree there. `markedMenuSlots` is written and read through `slot.index` on both
sides, so the container half is self-consistent. Left alone: changing the key space would
rewrite persisted `chestSlotLedger` keys for no behaviour change.

**Seven reads were wrong, and one of them corrupts rather than just failing to draw.** Fixed by
resolving the true inventory index from the stack's identity instead of trusting the number
(`playerSlotIndexOf`), which is right in every screen and costs a 41-slot scan only for a slot
whose number already disagreed:

- `renderHappyMarkers` - the reported symptom;
- `invMemoryKey` and `logClickMove` - creative's `ItemPickerMenu` has `containerId = 0`, the same
  as `inventoryMenu`, so the click ledger accepts its clicks as its own;
- `captureInventoryByUUID` / `captureInventoryBySlot` - snapshot keys;
- the keybind toggle's `invLocKey`, which **writes** `coords` on the record. Marking a box in
  creative's hotbar stored `inv:37` - a location that names no real slot, so position memory
  cannot find the box again on the next resync.

**Creative is supported, because it fell out of the fix.** No contorting was needed: it is the
same helper at every site.

## Verification

`./gradlew build` green (unit tests unchanged - the helper needs a live `Container` and an
`ItemStack`, so it is not a pure-Kotlin test). Dev-client repro run 2026-09-17: the marker draws
on a box in the creative **hotbar**, confirmed on screen.

The click ledger in the same session is the stronger evidence, because it exercises the half that
**writes**:

```
click: offhand > cursor Shulker Box (2c7eeb6b)
click: cursor > inv:14
click: inv:14 > cursor
click: cursor > hotbar:5
```

Three ranges, three correct keys. Run against `inventorySlotToKey` (0..8 -> `hotbar:`,
9..35 -> `inv:`, 40 -> `offhand`), the same clicks before the fix would have read:

| creative slot | wrapper `containerSlot` | old key | now |
|---|---|---|---|
| hotbar 5 | 41 | `slot:41` | `hotbar:5` |
| **hotbar 4** | **40** | **`offhand`** | `hotbar:4` |
| offhand | 45 | `slot:45` | `offhand` |
| armor | 5..8 | `hotbar:6`..`hotbar:9` | (not inventory) |

Hotbar slot 4 is why this was worth promoting. It did not produce a nonsense key that fails
loudly - it produced a **valid key naming a different real slot**, so position memory would have
restored that box to the offhand on the next resync.

**fsync and the rest of the durability pile are not this ticket.** See
[Kill the client mid-write](014-kill-the-client-mid-write.md).
