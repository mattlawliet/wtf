# Client-only shulker tracking: hooks, prior art, identity, pitfalls

Research date 2026-12-20. Target: Minecraft 26.2 (Mojang names), Fabric API 0.153.0+26.2 (`gradle.properties`).
Sources are primary only:

- **MC** = `javap -c -p` on `~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-{clientonly,common}-deobf/26.2/*.jar`. These are unobfuscated, so the bytecode call graph is authoritative. No decompiler is installed, so the citations name the class and method, not line numbers.
- **FAPI** = Fabric API module jars in `~/.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/` (`fabric-lifecycle-events-v1-4.1.10`, `fabric-events-interaction-v0-5.3.11`, `fabric-screen-api-v1-5.2.x`).
- **GitHub** links are pinned to commit SHAs.

Abbreviations: `CPL` = `net.minecraft.client.multiplayer.ClientPacketListener`, `ACM` = `net.minecraft.world.inventory.AbstractContainerMenu`.

---

## 0. Summary of recommendations

### 0.1 Hooks that replace the 4-tick poll

Keep the model (`Sightings.observe` replaces a place's contents). Change *when* the model is fed. Set a dirty flag per place from the hooks below, then flush once at `ClientTickEvents.END_CLIENT_TICK`. Flushing once per tick keeps the departure and the arrival of a single click in the same flush. All the hooks are passive, so they send no packets.

| Change source | Hook (inject `TAIL` unless noted) | Marks dirty |
|---|---|---|
| Server full resync of a menu (open, stateId mismatch, `broadcastFullState`) | `CPL.handleContainerContent(ClientboundContainerSetContentPacket)` | `containerId==0` → Inventory+Cursor, else open container+Inventory+Cursor |
| Server single-slot correction | `CPL.handleContainerSetSlot(ClientboundContainerSetSlotPacket)` | same split by `getContainerId()` |
| Server cursor change | `CPL.handleSetCursorItem(ClientboundSetCursorItemPacket)` | Cursor |
| Server writes straight into the inventory (items given back when a menu closes, `Inventory.placeItemBackInInventory`) | `CPL.handleSetPlayerInventory(ClientboundSetPlayerInventoryPacket)` | Inventory |
| **Client-predicted clicks (the normal case, see 1.2)**, including clicks from IPN / Item Scroller | `ACM.clicked` (already mixed in: `AbstractContainerMenuMixin`) | open container+Inventory+Cursor |
| Creative inventory | `MultiPlayerGameMode.handleCreativeModeItemAdd/Drop` | Inventory |
| Screen opened / closed | `ScreenEvents.AFTER_INIT` + `ScreenEvents.remove(screen)` (FAPI, in use). `CPL.handleContainerClose` for a server-forced close | snapshot at close |
| Which block a screen belongs to | **`CPL.handleBlockEvent(ClientboundBlockEventPacket)` with `b0==1`** (chest, trapped chest, ender chest, shulker box), or `CPL.handleBlockUpdate` with barrel `OPEN=true` | binds the open menu to a server-confirmed pos |
| Dropped / ground boxes | `CPL.handleSetEntityData` TAIL (the ItemEntity stack arrives here, after `ENTITY_LOAD`), `CPL.handleTakeItemEntity` HEAD (already hooked), `ClientLevel.removeEntity` (already hooked) | Ground(entityId) |
| Chest or placed box gone | `CPL.handleBlockUpdate` / `handleChunkBlocksUpdate` at tracked positions, plus `ClientChunkEvents.CHUNK_LOAD` to check the positions inside a chunk that just loaded | replaces the 20-tick scan |
| Death | `ClientboundRespawnPacket` / `CommonPlayerSpawnInfo.lastDeathLocation` | Inventory boxes → Ground(death pos) |

**Inventory.getTimesChanged() alone is not enough.** Vanilla's recipe book uses this counter (`RecipeBookComponent` compares it every tick). But `Inventory.setItem`, which `handleSetPlayerInventory` calls, does not bump the counter. It is bumped only via `Slot.set → setChanged` (MC `Inventory.setItem`, `Slot.set`). Use it at most as a cheap extra trigger.

**Cheaper fingerprints.** `ItemContainerContents` is an immutable component. Cache `BoxSig` by the component instance (identity or weak map), so the sha256 runs once per distinct contents, not once per poll.

### 0.2 Gaps in the current design, ranked by impact

1. **Screen → block binding is a guess.** Today it is the last `UseBlockCallback` pos, else the crosshair for shulkers. Plugin GUIs, `/ec`, chest-shaped menus from NPCs, and right-clicks that open nothing all reuse `GENERIC_9xN` / `SHULKER_BOX` menus. `ClientboundOpenScreenPacket` carries only `containerId`, `type` and `title`, with no position (MC field list). The server *does* broadcast a `BlockEventPacket(pos, block, 1, openCount)` when a chest, ender chest or shulker box is opened (2.1). Require that event within ~2 ticks of `handleOpenScreen`, at or next to the used pos. No event means a virtual screen: don't file it under a position. This one rule fixes the misfiling of command and plugin GUIs, tells a real ender chest from `/ec`, and drops the crosshair fallback.
2. **Ground place is missing.** Q-drops, death drops, a placed box that is broken (it drops as an item first) and hopper or other-player pickups all go to "Not seen lately" today. ItemEntity data carries the full stack (`ItemEntity.DATA_ITEM`). Track Ground per entity id. On `handleTakeItemEntity`, `getPlayerId()` says who picked it up: you (it pairs with the inventory arrival) or someone else (→ "taken by <name>").
3. **Death.** All inventory boxes leave at once with no arrival anywhere. `CommonPlayerSpawnInfo.lastDeathLocation` (`Optional<GlobalPos>`) gives the place. Better still, the item entities show up there if the chunk is loaded.
4. **Missing-block check is a blind 20-tick scan and misses offline changes.** Use block-update hooks for live changes. On `CHUNK_LOAD`, check the tracked positions in that chunk. Only a loaded chunk with no matching block entity is evidence.
5. **Server/world key = `server.ip` only.** Proxy networks (Velocity/Bungee) share one IP across backends that all have `minecraft:overworld`. ChestTracker notes that hub transfers fire `JOIN` without `DISCONNECT` (2.2). Reset per-session state on every `JOIN` / `handleLogin`. Consider adding `CommonPlayerSpawnInfo.seed`, the hashed seed sent to clients, as a cheap backend discriminator.
6. **Moves while a chest is closed are invisible.** No vanilla packet carries the contents of a closed container. Only the opener receives them (1.1). Hoppers and other players change chests unseen. That is the right reason for "seen at <time>" wording. It cannot be fixed client-only, and MiniHUD's workaround needs op or a server mod (2.4).
7. **Creative mode.** Creative clicks are client-authoritative, and clone, delete and pick-block create or delete twins freely. Suspend "Not seen lately" (lost) bookkeeping while `GameType.CREATIVE`, or tag those sightings.

---

## 1. Packets and handlers (Q1)

### 1.1 What each packet reveals

All handlers are `public void handleX(Packet)` on `CPL` and start with `PacketUtils.ensureRunningOnSameThread`. So a `TAIL` inject runs on the client thread after the menu or inventory has been updated (MC `CPL`).

| Packet | Fields (MC) | Client handler behaviour (MC bytecode) | Use for wtf |
|---|---|---|---|
| `ClientboundOpenScreenPacket` | `containerId`, `MenuType type`, `Component title` | `MenuScreens.create(type, mc, id, title)`. **No position.** | Title tells custom name or translatable `container.*` key. Menu type tells shulker vs chest-shaped |
| `ClientboundContainerSetContentPacket` (record) | `containerId, stateId, List<ItemStack> items, ItemStack carriedItem` | id 0 → `player.inventoryMenu.initializeContents`. Else, if id == `containerMenu.containerId` → `containerMenu.initializeContents`. Packets for other ids are **silently dropped** | Full snapshot of container + player slots + cursor |
| `ClientboundContainerSetSlotPacket` | `containerId, stateId, slot, item` | id 0 → `inventoryMenu.setItem` (hotbar pop animation). Else, if it matches the open menu (and is not creative id 0) → `containerMenu.setItem`. Creative screen also does `inventoryMenu.setRemoteSlot` + `broadcastChanges` | Single-slot delta |
| `ClientboundSetCursorItemPacket` | `contents` | `containerMenu.setCarried` unless the creative screen is open | Cursor |
| `ClientboundSetPlayerInventoryPacket` | `slot, contents` | `player.getInventory().setItem(slot, …)`. Bypasses menus and `timesChanged` | Sent by `Inventory.placeItemBackInInventory` (server, MC `Inventory.createInventoryUpdatePacket`), e.g. items returned when a menu closes |
| `ClientboundContainerClosePacket` | id | `LocalPlayer.clientSideCloseContainer()` | Server-forced close. Snapshot before it (HEAD) |
| `ClientboundBlockEntityDataPacket` | pos, type, tag | updates the BE if present | **Chests and shulker boxes never send it.** `ChestBlockEntity`, `ShulkerBoxBlockEntity`, `BarrelBlockEntity`, `EnderChestBlockEntity` and `BaseContainerBlockEntity` don't override `getUpdatePacket/getUpdateTag` (MC `javap -p`), so contents and custom names never reach other clients |
| `ClientboundBlockEventPacket` | `pos, block, b0, b1` | `ClientLevel.blockEvent` → `BlockEntity.triggerEvent` | **Open/close of chest, ender chest, shulker at a pos** (2.1) |
| `ClientboundBlockUpdatePacket` / `SectionBlocksUpdatePacket` | pos, state | `ClientLevel.setServerVerifiedBlockState` | Container placed or broken; barrel `OPEN` toggles |
| `ClientboundAddEntityPacket` + `ClientboundSetEntityDataPacket` | entity; `packedItems` | sent together in a `ClientboundBundlePacket` (MC `ServerEntity.sendPairingData`). Data applied by `SynchedEntityData.assignValues` | ItemEntity stack (`ItemEntity.DATA_ITEM`). It is empty at `ClientEntityEvents.ENTITY_LOAD` time, so hook `handleSetEntityData` |
| `ClientboundTakeItemEntityPacket` | `itemId, playerId, amount` | pickup particle; `ItemStack.shrink(amount)`; removes the entity if empty | Who picked up a ground box |
| `ClientboundRespawnPacket` / `ClientboundLoginPacket` | `CommonPlayerSpawnInfo{dimension, seed, gameType, lastDeathLocation …}` | — | Dimension changes, death place, game mode, backend hint |

### 1.2 Why packets alone miss most moves

On the server, `ServerGamePacketListenerImpl.handleContainerClick` does the following (MC bytecode order):

1. `menu.suppressRemoteUpdates()`
2. `menu.clicked(...)`
3. For each `changedSlots` entry, `menu.setRemoteSlotUnsafe(slot, HashedStack)`, then `menu.setRemoteCarried(...)`
4. `menu.resumeRemoteUpdates()`
5. `broadcastFullState()` if the stateId mismatched, else `broadcastChanges()`

The server records the client's *claimed* result as already known. So when the client's prediction is right, **no slot packet comes back**. The client applies the change itself: `MultiPlayerGameMode.handleContainerInput` calls `ACM.clicked` locally and then sends `ServerboundContainerClickPacket` with hashed stacks (MC bytecode).

So:

- Hooking only `handleContainerSetSlot` / `handleContainerContent` misses ordinary shift-clicks and drags. `ACM.clicked` TAIL (or a tick-end flush) is required. The poll covers this today, and the dirty-flag scheme needs the `clicked` hook to do the same.
- The existing `MultiPlayerGameModeMixin` correctly hashes stacks without the client stamp. With stamps dropped in 3.0 it can go.

### 1.3 Fabric API: what exists

- No Fabric event for container contents or slot changes. Fabric's networking API covers custom payloads only. Container sync needs mixins on `CPL` / `ACM`.
- `ScreenEvents.BEFORE_INIT/AFTER_INIT`, `ScreenEvents.remove(screen)` (FAPI `fabric-screen-api-v1`).
- `UseBlockCallback`, `UseEntityCallback`, `ClientPlayerBlockBreakEvents.AFTER(level, player, pos, state)` (FAPI `fabric-events-interaction-v0`).
- `ClientChunkEvents.CHUNK_LOAD/UNLOAD`, `ClientBlockEntityEvents.BLOCK_ENTITY_LOAD/UNLOAD`, `ClientEntityEvents.ENTITY_LOAD/UNLOAD` (FAPI `fabric-lifecycle-events-v1`). `BLOCK_ENTITY_UNLOAD` fires for both chunk unload and removal, so it can't prove a block was broken. Use `ClientPlayerBlockBreakEvents.AFTER` for the player's own breaks and block updates for everyone else's.
- `ClientPlayConnectionEvents.JOIN/DISCONNECT`, `ClientSendMessageEvents.COMMAND` (used by ChestTracker, 2.2).

---

## 2. How existing mods do it (Q2)

### 2.1 Vanilla signal nobody uses: open-count block events

- `ShulkerBoxBlockEntity.startOpen(ContainerUser)` skips spectators, then does `openCount++` and `level.blockEvent(worldPosition, block, 1, openCount)`. `stopOpen` mirrors it (MC bytecode).
- Chests, trapped chests and ender chests go `ContainerOpenersCounter.incrementOpeners → openerCountChanged → ChestBlockEntity.signalOpenCount → Level.blockEvent(pos, block, 1, count)` (MC).
- Barrels instead set the `OPEN` blockstate (`BarrelBlockEntity$1.onOpen → updateBlockState(state, true)`), which arrives as a block update.
- `ShulkerBoxMenu` and `ChestMenu` constructors call `container.startOpen(player)`. For a double chest the container is a `CompoundContainer` over both halves (MC).
- `ServerLevel.runBlockEvents` broadcasts `ClientboundBlockEventPacket` to players within **64 blocks** in the same dimension, at the end of the server tick (MC). It arrives right after the `OpenScreen` packet, usually the same or the next client tick.

This is server-confirmed, works for others' opens too, and sends no packets. Caveats:

- An already-open container still emits (count 1→2), so match on the count increasing.
- Plugin "virtual" inventories emit nothing. That is the point.
- A double chest emits from both halves; canonicalise as today.

None of the surveyed mods use it. They all rely on the last-clicked block.

### 2.2 Chest Tracker (JackFred2), branch `1.21.4` @ `0ef878fc`

Base: https://github.com/JackFred2/ChestTracker/blob/0ef878fc331d3ba86506da4adf536d404d98dad3/src/client/java/red/jackf/chesttracker/

- **Which block a screen belongs to:** `impl/providers/InteractionTrackerImpl.java` stores the last `UseBlockCallback` hit, main hand only. `UseEntityCallback` clears it, and so does `ClientSendMessageEvents.COMMAND` (`impl/providers/ProviderHandler.java#setupEvents`). Same approach as our `lastUsedBlockPos`, plus the clears we lack: entity use and commands.
- **When it records:** only on **screen close**. `ChestTracker.java` registers `ScreenEvents.remove(screen)` → `provider.onScreenClose(ScreenCloseContextImpl.createFor(screen))`. Items are `menu.slots` whose `container` is not an `Inventory` (`impl/providers/ScreenCloseContextImpl.java`, `api/providers/ProviderUtils.isPlayerSlot`). No packet hooks for contents. Its only `ClientPacketListener` mixin is `handleRespawn`, for dimension changes (`mixins/ClientPacketListenerMixin.java`).
- **Keys:** a memory bank per connection, from JackFredLib `Coordinate`: `multiplayer/<sanitized ip>`, `singleplayer/<levelId>`, `realms/<id>`, `lan/<motd>` ([CoordinateGrabber.java @ 48632873](https://github.com/JackFred2/JackFredLib/blob/486328739421769b7cceae7d88e270be1f1751e9/jackfredlib-gps/src/client/java/red/jackf/jackfredlib/client/impl/gps/CoordinateGrabber.java)). Inside the bank: memory key = dimension id, then `BlockPos` (`api/memory/CommonKeys.java`). Hub servers: `JOIN` fires again on sub-server transfer without `DISCONNECT`, so it reloads when the coordinate differs (`ProviderHandler.setupEvents` comment).
- **Double chests:** WhereIsIt `ConnectedBlocksGrabber` adds `pos.relative(ChestBlock.getConnectedDirection(state))` and sorts by `BlockPos.asLong`. The first entry is the root key, the rest are `otherPositions` ([DefaultConnectedBlocksGrabbers.java @ 28f9796d](https://github.com/JackFred2/WhereIsIt/blob/28f9796df131d5aba5b559fba0243c5450965734/src/main/java/red/jackf/whereisit/defaults/DefaultConnectedBlocksGrabbers.java)). Equivalent to our `canonicalChestPos`.
- **Ender chests:** one override key `chesttracker:ender_chest` at `BlockPos.ZERO`. Detected by the clicked block being `Blocks.ENDER_CHEST`, **or** the last command being one of `ec, ender, enderchest, echest` (a hard-coded set, marked "todo configurable") (`impl/DefaultChestTrackerPlugin.java`).
- **Renamed containers:** the title counts as a custom name iff it contains no `TranslatableContents` anywhere in its sibling tree (`DefaultChestTrackerPlugin.containsTranslatable`). Ours checks only the root contents, so a plugin title like `literal("") + translatable(...)` would be misread.
- **Placed shulkers:** `BlockItem.place` mixin after `Block.setPlacedBy` → `AfterPlayerPlaceBlock` → creates a memory from the stack's `CONTAINER` + `CUSTOM_NAME` at the placed pos (`mixins/BlockItemMixin.java`, `api/providers/defaults/DefaultProvider.onBlockPlaced`). Matches our `placed()`.
- **Stale/unseen changes:** no detection. `impl/memory/MemoryIntegrity.java` removes memories:
  - on the player's own block break (`Block.destroy` mixin), and
  - by a periodic check of one entry per tick, every 600 ticks per key: within 32 blocks and in a loaded chunk, if the BE is missing or the wrong type, the memory is removed. Optional expiry (real time / world time / loaded time) also removes memories; named ones can be exempt.
- **Screens ignored:** a blacklist of workstation screens plus `InventoryScreen` and `CreativeModeInventoryScreen`.
- **Identity:** none. A memory is a list of `ItemStack`s per position, replaced wholesale on close. Nested search into shulker contents is WhereIsIt `NestedItemsGrabber` reading `DataComponents.CONTAINER` / `BUNDLE_CONTENTS` (`DefaultNestedItemsGrabbers.java`).

### 2.3 Inventory Profiles Next (blackd), `all-in-one` @ `a0b16d95`

A sorter, not a tracker. It classifies menus by container class into `ContainerType` sets (`SORTABLE_STORAGE`, `PLAYER`, …) ([ContainerTypes.kt](https://github.com/blackd/Inventory-Profiles/blob/a0b16d955128421a6c6f07ef3238d974ebd58785/platforms/shared-1.20.5+/src/main/java/org/anti_ad/mc/ipnext/inventory/ContainerTypes.kt)). It issues clicks through `ContainerClicker`, optionally spaced by an `interval` timer ([ContainerClicker.kt](https://github.com/blackd/Inventory-Profiles/blob/a0b16d955128421a6c6f07ef3238d974ebd58785/platforms/shared-1.20.5+/src/main/java/org/anti_ad/mc/ipnext/inventory/ContainerClicker.kt)).

Relevance: its clicks go through `MultiPlayerGameMode.handleContainerInput → ACM.clicked`, so our `clicked` hook sees them. A sort may fire dozens of clicks in one tick, and the tick-end flush absorbs that.

### 2.4 Item Scroller / MiniHUD / Litematica (sakura-ryoko forks, `26.4`)

- Item Scroller ([MixinClientPacketListener @ 078e814b](https://github.com/sakura-ryoko/itemscroller/blob/078e814b8f6bdfb2f97e7efba9180904c91ac031/src/main/java/fi/dy/masa/itemscroller/mixin/network/MixinClientPacketListener.java)):
  - It can **buffer** `ClientboundContainerSetContent/SetSlot` packets: it cancels them right after `ensureRunningOnSameThread` and replays them later.
  - It uses a `REQUEST_STATS` → `ClientboundAwardStatsPacket` round trip as a "pong" to know when the server has processed its clicks (`util/InventoryUtils.java`).
  - Pitfall for us: with Item Scroller installed, slot packets can arrive late and out of their natural tick. Tolerate state that briefly disagrees, which the 2 s pairing window does. Don't assume one packet per click.
- MiniHUD ([MixinClientPacketListener @ 47fc7a77](https://github.com/sakura-ryoko/minihud/blob/47fc7a7728dd4cfaadab56bc6dc81b9a2474316c/src/main/java/fi/dy/masa/minihud/mixin/network/MixinClientPacketListener.java)):
  - It hooks `handleBlockUpdate`, `handleLevelChunkWithLight` and `handleChunkBlocksUpdate` at `RETURN` for block-change tracking. That is the pattern recommended for gap 4.
  - For closed-container contents it needs the Servux server mod, or the vanilla `DebugQueryHandler.queryBlockEntityTag` (`data/EntityDataManager.java` ~L523–551). That query is gated on `hasOpStatus` and **sends packets**, so it is not an option for wtf.
- Litematica: same network mixin family. Nothing container-location specific.

### 2.5 Topic-by-topic comparison

| Topic | ChestTracker | wtf now | Recommendation |
|---|---|---|---|
| Key | ip / levelId → dim → pos | `server_<ip>` → dim → pos | + reset on every JOIN; optional seed hash |
| Screen → block | last UseBlock (cleared by entity use and commands) | last UseBlock ≤60 ticks, consumed once | + BlockEvent confirmation (2.1); clear on UseEntity/command |
| Double chest | sorted connected list, first = root | `canonicalChestPos` | same |
| Ender chest | block == ender_chest or `/ec`-style command | translatable title, literal "Ender Chest", or block | add command set (configurable); BlockEvent from an `ENDER_CHEST` block |
| Renamed | no translatable anywhere in tree | root contents only | walk siblings |
| Shulker edits | memory at pos replaced on close | `contentChanged` while open | fine |
| Unseen changes | expiry + periodic BE check | "Not seen lately" + 20-tick check | block-update + chunk-load hooks |
| Server resync | n/a (close-only) | poll | `handleContainerContent` TAIL |
| Command screens | command clears interaction | no click → not filed | keep, plus BlockEvent |
| Menu ids | n/a | `containerId != 0` | ok; vanilla drops packets for stale ids |
| Cursor | ignored | Place.Cursor | keep (needed for pairing) |
| Creative | screen blacklisted | polled | suspend lost logic |

---

## 3. Identity without server help (Q3)

- **CUSTOM_DATA stamps:** client-side only. The server never sees them, so any `SetContent`/`SetSlot` resync, or any server that rebuilds stacks, wipes them. The click hash must also have the stamp removed (our `MultiPlayerGameModeMixin`), or the server sees a stateId/hash mismatch and resyncs the whole menu. Dropping stamps in 3.0 is consistent with this. No surveyed mod stamps items.
- **Content fingerprint** (item type + custom name + contents with counts): the only identity the client can see in every place, including other people's placed boxes (via the title and slots of the open menu) and ground items (via `DATA_ITEM`). Weakness: twins. The design already accepts "twins share a mark". The multiset diff in `Sightings.observe` is right for twins in one place.
- **Slot continuity:** inside one open menu, a click that moves stack *A* from slot *i* to slot *j* is known exactly at `ACM.clicked` (slotId and button are forwarded today; SWAP names both). That is stronger than timing for in-menu moves, and can pair twin moves without ambiguity. Across server corrections, `stateId` changes, so treat a `handleContainerContent` as a fresh observation.
- **Timing pairing:** valid. A click's departure and arrival are applied in the same client tick (local prediction). A server-side move updates both menus in the same `broadcastChanges` (same server tick). 2 s is generous. Item Scroller buffering (2.4) is the main reason to keep it that wide. ItemEntity pickups pair via `TakeItemEntity.playerId == localPlayer.id`.
- **What the cited mods do:** nothing comparable. ChestTracker and WhereIsIt keep per-position snapshots only, with no cross-place identity. wtf's pairing goes beyond the prior art; there is no reference design to copy.

---

## 4. Pitfalls and how they are avoided (Q4)

1. **Crosshair at screen-open time.** The screen arrives a round-trip after the click. ChestTracker and wtf both record at `UseBlockCallback` time. Remaining hole: a click that opens nothing, then `/ec` within TTL. wtf consumes the pos once, and ChestTracker clears it on commands. Fix: BlockEvent confirmation.
2. **Virtual/plugin GUIs that look like chests.** The `OpenScreen` packet has no pos. Only the clicked block or the BlockEvent ties a screen to the world. Never fall back to the crosshair.
3. **Packets for a closed menu are discarded** (`containerId` mismatch). Snapshot at `ScreenEvents.remove` and at `handleContainerClose` HEAD. Don't expect late updates.
4. **Client prediction means no echo** (1.2). Hook `ACM.clicked`, not just the packets.
5. **`SetPlayerInventory` bypasses menus and the `timesChanged` counter.** Hook it directly.
6. **ItemEntity stack is empty at `ENTITY_LOAD`.** The data comes in the next packet of the same bundle. Read it at `handleSetEntityData`.
7. **`BLOCK_ENTITY_UNLOAD` and chunk unload ≠ broken.** Only a loaded-chunk observation is evidence (ChestTracker's `level.isLoaded` + 32-block range; ours: `isLoaded`).
8. **Hub/proxy servers.** One IP, many worlds; `JOIN` without `DISCONNECT`. Reset session state on JOIN.
9. **Sibling-tree titles.** Treat a title as custom iff no `TranslatableContents` appears anywhere in it.
10. **Creative.** Client-authoritative slots; `handleContainerSetSlot` special-cases `CreativeModeInventoryScreen`, and `handleSetCursorItem` ignores the cursor there. Suspend loss bookkeeping.
11. **Paper item obfuscation** (`anticheat.obfuscation.items.enable-item-obfuscation`, default `false`) hides components of items "from other players" ([Paper global config](https://docs.papermc.io/paper/reference/global-configuration/#anticheat_obfuscation_items)). A separate `oversized-item-component-sanitizer` lists `minecraft:container` among the components it handles. **Unverified:** whether either strips `CONTAINER` from dropped ItemEntities. If it does, ground fingerprints would differ from the inventory fingerprint. Pair ground→inventory on item type + name when the contents are missing.
12. **Spectators** don't trigger shulker open events (`isSpectator` check in `startOpen`).
13. **Anti-cheat.** Everything above is passive (mixin `TAIL`/`HEAD` on handlers, events). Don't adopt MiniHUD's tag query or Item Scroller's stats ping, because both send packets.
