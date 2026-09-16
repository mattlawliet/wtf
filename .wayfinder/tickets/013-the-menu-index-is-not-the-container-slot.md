---
id: "013"
title: The menu index is not the container slot
type: task
status: open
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
