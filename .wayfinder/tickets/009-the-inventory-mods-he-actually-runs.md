---
id: "009"
title: The inventory mods he actually runs
type: task
status: closed
assignee: claude (session 2026-09-15)
blocked_by: []
parent: map
---

## Question

WTF has only ever been tested against vanilla clicking. The boss plays with masa's
**itemscroller 0.32.1** (scroll-move, drag-move, mass-move, villager trade moves) and
**tweakeroo 0.29.3**, plus **peek 1.5.1**, **bundles-beyond**, **map-in-slot** and **JEI**. No
Mouse Tweaks - itemscroller is the mod that does that job here.

**Already established (2026-09-15, by reading the jars):**

- itemscroller and malilib move items through `MultiPlayerGameMode.handleContainerInput` -
  26.2's name for `handleInventoryMouseClick` - in `fi.dy.masa.itemscroller.util.InventoryUtils`
  and `fi.dy.masa.malilib.util.InventoryUtils`.
- That vanilla method calls `AbstractContainerMenu.clicked`, which is exactly what
  `AbstractContainerMenuMixin` hooks at HEAD and TAIL.

So the ledger **does** see these moves in principle. This ticket is about what that principle
costs and where it still breaks:

- **Volume.** A mass-move fires many `clicked` calls in quick succession, and `onMenuClickPre`
  runs `captureMenuShulkers(menu, copy = true)` on every one - a full menu walk plus an
  `ItemStack.copy()` per shulker - with a second walk in `onMenuClickPost`. On a double chest of
  boxes that is 54 slot reads and up to 54 copies **per click**. Never measured under a mod that
  clicks thirty times in a tick.
- **Scroll-moving a single box at a time.** itemscroller can move one item per wheel notch. Each
  is a separate click, so the pre/post pairing should hold - but a marked box crossing between
  containers thirty times a second is the worst case for the "one source, one destination"
  fallback that the anvil rename depends on.
- **peek.** It shows a container's contents without opening it. If it does that by opening a
  real menu, WTF's `AFTER_INIT` chest handling may treat a peek as a chest open and close,
  writing ledger and persisted-ledger entries for a container the player never opened. If it
  renders an overlay instead, it is harmless. **Unknown - check before testing.**
- **tweakeroo's hand restock** swaps a depleted stack for a fresh one from the inventory,
  outside any screen. If it can move a shulker box, the scan is the only thing that will notice.
- **Villager trade moves and crafting moves** in itemscroller shuffle whole inventories.

## Settle

The dev client runs with itemscroller, malilib, tweakeroo and peek installed; every movement
gesture the boss actually uses keeps one record per box, with the marker following it; anything
that does not is either fixed or written down here as a known limit with the reason.

## Findings 2026-09-15 (first run with itemscroller, malilib, tweakeroo)

itemscroller is **not** the problem. Its moves go through `handleContainerInput` -> `clicked`,
the ledger follows them, and the log shows identity carried correctly across an alt-click that
moved three boxes out to a chest and back (`ledger: s87 -> s6`, `click: hotbar:7 > container
slot 7`, and the reverse). What the run exposed were three defects of our own:

1. **The player's own inventory was being treated as a chest.** `AFTER_INIT` ran the chest path
   for any `AbstractContainerScreen`, and `InventoryScreen` is one; with no block entity,
   `getContainerBlockPos` fell through to `mc.hitResult`. Pressing E while facing a chest logged
   `handleChestScreen: container at minecraft:overworld:-4_-61_-7 (from hitResult)` and ran the
   whole close path - including writing the player's own inventory into that chest's persisted
   ledger. **Fixed**: container id 0 is the player's own menu, so the chest path now requires a
   non-zero id, which also excludes the creative inventory.
2. **The cleanup pass left orphans pointing at inventory slots.** It flipped `state` to `ex-inv`
   and left `coords` holding `hotbar:1`, so the list showed "external" entries located at
   `minecraft:overworld:hotbar:1`. It also never set `changed`, so the flip was often not saved
   at all. **Fixed**, plus a v17 migration repairing entries already written that way, and a list
   that says "location unknown" rather than a dimension with nothing after it.
3. **Identical boxes moved in bulk cannot be re-homed.** Split out as
   [Identical boxes that move together](010-identical-boxes-that-move-together.md) - it needs a
   decision about whether indistinguishable boxes are interchangeable, not a patch.

Still untested here: peek (wants Fabric Loader 0.19.3, the project pins 0.19.2), tweakeroo's hand
restock, villager and crafting moves, and the volume question - whether two full menu snapshots
per click cost anything visible during a mass-move.

## Closed 2026-09-24: the scenarios, run again beside his mods

`WTF_GAMETEST_MODS=run/mods` loads itemscroller, malilib, tweakeroo and peek into the client
gametests and runs every scenario beside them. All pass.

- **peek**: the loader pin is now 0.19.3, so it loads in the dev client (it is in `run/mods`).
  Hovering a marked box in the inventory with peek's preview up - no crash, mark intact.
- **the volume question**: 27 shift-clicks in one tick cost 5.6 ms in total, **0.21 ms per
  click**, with both menu snapshots. Not visible.
- **crafting**: dyeing a marked box - found a defect, fixed in 016.
- **fast clicks** (what itemscroller's cursor moves do): found the ghost-cursor defect, fixed
  in 016.
- **tweakeroo hand restock: untested.** Its restock runs from its own hooks around a right-click
  use and the harness's key press does not reach them; the scenario reports UNTESTED rather than
  passing. He has the tweak switched off (`tweakHandRestock: false` in the instance), so this was
  not chased further.
- **villager moves: not run.** Villagers do not trade shulker boxes; a box moved within the
  inventory while a merchant screen is open is an ordinary menu click.
