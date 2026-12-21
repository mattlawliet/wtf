package dev.matt.wtf.client

import com.google.gson.Gson
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity
import java.io.File
import java.util.Base64

// 3.0: turns what the client can see into Sightings observations, and keeps
// them in config/wtf/<server>/boxes.json. Runs beside the 2.x tracker until
// that one is removed; nothing here writes to it.
object BoxObserver {
    val sightings = Sightings()

    // The pure model only knows a box by its signature; the screen needs the
    // stack itself (icon, contents grid). Same sig = same look, so one is enough.
    private val stackBySig = HashMap<BoxSig, ItemStack>()
    private val encoded = HashMap<BoxSig, String>() // save cache: base64 NBT per stack
    private val lastObserved = HashMap<Place, Map<Int, BoxSig>>()
    private var ticks = 0
    private var file: File? = null
    private var lastWritten: String? = null
    private var shulkerScreen: ShulkerBoxScreen? = null
    private var shulkerPlace: Place.Placed? = null
    private val gson = Gson()

    private class SavedStack(val sig: BoxSig?, val nbt: String?)
    private class BoxesFile(val boxes: SavedBoxes?, val stacks: List<SavedStack>?)

    fun stackOf(sig: BoxSig): ItemStack = stackBySig[sig] ?: ItemStack.EMPTY

    fun contentsOf(sig: BoxSig): List<ItemStack> {
        val out = net.minecraft.core.NonNullList.withSize(27, ItemStack.EMPTY)
        stackOf(sig).get(DataComponents.CONTAINER)?.copyInto(out)
        return out
    }

    fun sigOf(stack: ItemStack): BoxSig? {
        if (stack.isEmpty || !WTFClient.isTrackableShulker(stack)) return null
        val sig = BoxSig(
            BuiltInRegistries.ITEM.getKey(stack.item).toString(),
            stack.get(DataComponents.CUSTOM_NAME)?.string ?: "",
            contentsHash(stack.get(DataComponents.CONTAINER)),
        )
        if (sig !in stackBySig) stackBySig[sig] = stack.copyWithCount(1)
        return sig
    }

    // Same contents give the same string in every game session. The 2.x
    // fingerprint mixed in Item identity hashes, which change per launch, so
    // every saved box looked new after a restart. Hashing the codec form uses
    // registry ids and component values only.
    // ponytail: cache cleared when it hits 4096, an LRU if that ever thrashes.
    private val hashCache = HashMap<ItemContainerContents, String>()
    private val emptyContents = "empty"

    fun contentsHash(c: ItemContainerContents?): String {
        if (c == null || c == ItemContainerContents.EMPTY) return emptyContents
        hashCache[c]?.let { return it }
        val ops = net.minecraft.resources.RegistryOps.create(
            net.minecraft.nbt.NbtOps.INSTANCE,
            Minecraft.getInstance().level?.registryAccess() ?: return emptyContents,
        )
        val tag = ItemContainerContents.CODEC.encodeStart(ops, c).result().orElse(null)?.toString() ?: return emptyContents
        val hex = java.security.MessageDigest.getInstance("SHA-256").digest(tag.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        if (hashCache.size >= 4096) hashCache.clear()
        hashCache[c] = hex
        return hex
    }

    // ---------------------------------------------------------------- marks
    // A mark is on one box, found by where it sits: the place and slot of a
    // menu slot, the cursor, an inventory index. The stack must still look
    // like what was seen there, so a star never shows on a box that just moved in.

    private var openPlace: Place? = null // the world container being fed, if any

    private fun placeOf(slot: net.minecraft.world.inventory.Slot): Place? {
        val player = Minecraft.getInstance().player ?: return null
        return if (slot.container === player.inventory) Place.Inventory else openPlace
    }

    fun isMarked(slot: net.minecraft.world.inventory.Slot): Boolean {
        val place = placeOf(slot) ?: return false
        return sightings.markedAt(place, slot.containerSlot, sigOf(slot.item) ?: return false)
    }

    fun isMarkedInInventory(index: Int, stack: ItemStack): Boolean =
        sightings.markedAt(Place.Inventory, index, sigOf(stack) ?: return false)

    fun isCarriedMarked(stack: ItemStack): Boolean =
        sightings.markedAt(Place.Cursor, 0, sigOf(stack) ?: return false)

    /** Flips the mark of the box in [slot]; its new state, null if no box is known there. */
    fun toggle(slot: net.minecraft.world.inventory.Slot): Boolean? {
        Minecraft.getInstance().let { poll(it) } // the box may have just moved in
        return sightings.toggleAt(placeOf(slot) ?: return null, slot.containerSlot)
    }

    fun openPlacedMarked(): Boolean? = sightings.at(shulkerPlace ?: return null).firstOrNull()?.marked

    /** Flips the open placed box's mark; its new state, or null if not seen yet. */
    fun toggleOpenPlaced(): Boolean? {
        Minecraft.getInstance().let { poll(it) } // a just-deleted box is seen again first
        return sightings.toggleAt(shulkerPlace ?: return null, 0)
    }

    /** Deletes a box from the list. If it is still there, the next look brings it back unmarked. */
    fun forget(s: Sighting) {
        sightings.forget(s)
        lastObserved.remove(s.place)
        save()
    }

    fun reset() {
        sightings.restore(emptyList(), emptyList())
        sightings.pendingMarks.clear()
        legacySigs.clear()
        openPlace = null
        stackBySig.clear(); encoded.clear(); lastObserved.clear()
        file = null; lastWritten = null; shulkerScreen = null; shulkerPlace = null
    }

    // ---------------------------------------------------------------- save

    fun load() {
        reset()
        val f = File(WTFClient.worldDir() ?: return, "boxes.json")
        file = f
        val loaded = loadNewestSave(f, { c -> runCatching { gson.fromJson(c.readText(), BoxesFile::class.java) }.getOrNull() }, WTFClient::log)
        if (loaded == null) return importLegacy()
        // v1 sigs hold per-launch hashes that can never match again: keep nothing.
        val boxes = loaded.value.boxes?.takeIf { it.version >= SAVE_VERSION }
        if (boxes == null) return importLegacy()
        sightings.load(boxes)
        for (b in WTFClient.legacyBoxes()) sigOf(b.stack)?.let { legacySigs[b.id] = it }
        WTFClient.keepLegacy(legacySigs.keys)
        for (s in loaded.value.stacks.orEmpty()) {
            val sig = s.sig ?: continue
            val nbt = s.nbt ?: continue
            val stack = runCatching { WTFClient.decodeStack(Base64.getDecoder().decode(nbt)) }.getOrNull() ?: continue
            if (stack.isEmpty) continue
            stackBySig[sig] = stack
            encoded[sig] = nbt
        }
        lastWritten = null
    }

    /**
     * First 3.0 join on this server: take the 2.x boxes where 2.x last saw
     * them. Seeing a place replaces whatever was imported there, so a stale
     * 2.x belief lasts only until the player looks. Boxes 2.x had in the
     * inventory become pending marks: the next poll finds them.
     */
    private fun importLegacy() {
        val seen = LinkedHashMap<Pair<Place, Int>, Sighting>()
        val lost = ArrayList<Sighting>()
        val ids = HashMap<Sighting, String>() // which 2.x record each import came from
        val legacy = WTFClient.legacyBoxes()
        for (b in legacy.sortedBy { it.e.last_update_time.toLongOrNull() ?: 0L }) {
            val sig = sigOf(b.stack) ?: continue
            val at = b.e.last_update_time.toLongOrNull() ?: 0L
            if (b.e.state == "inv") { if (b.e.happy) sightings.pendingMarks += sig; legacySigs[b.id] = sig; continue }
            val where = legacyPlace(b.e.state, b.e.dim, b.e.coords, b.e.slotIndex)
            val s = Sighting(where?.first ?: Place.Inventory, where?.second ?: 0, sig, at, b.e.happy)
            ids[s] = b.id
            if (where == null) lost += s else seen[where] = s // newest wins a slot
        }
        // 2.x often kept a stale "lost" record of a box it also had somewhere
        // real; showing both would list the box twice.
        // ponytail: drops a true lost twin too, rare enough for a one-off import.
        lost.removeAll { l -> seen.values.any { it.sig == l.sig } }
        sightings.restore(seen.values.toList(), lost)
        // Older copies and stale duplicates were not imported: drop them now.
        for (s in seen.values + lost) legacySigs[ids.getValue(s)] = s.sig
        WTFClient.keepLegacy(legacySigs.keys)
        if (legacy.isNotEmpty()) org.slf4j.LoggerFactory.getLogger("wtf").info("imported 2.x: ${seen.size} placed, ${lost.size} lost, ${sightings.pendingMarks.size} in inventory")
    }

    // ponytail: rebuilds the JSON every 5 s and writes only when it differs.
    // Stack NBT is cached per sig, so this is string work over at most a few
    // hundred entries. A dirty flag is the upgrade if saves ever show in a profile.
    fun save() {
        val f = file ?: return
        val live = (sightings.all() + sightings.notSeenLately()).map { it.sig }.toSet() + sightings.pendingMarks
        stackBySig.keys.retainAll(live + lastObserved.values.flatMap { it.values })
        val stacks = stackBySig.filterKeys { it in live }.mapNotNull { (sig, stack) ->
            val nbt = encoded.getOrPut(sig) {
                WTFClient.encodeStack(stack)?.let { Base64.getEncoder().encodeToString(it) } ?: return@mapNotNull null
            }
            SavedStack(sig, nbt)
        }
        val json = gson.toJson(BoxesFile(sightings.snapshot(), stacks))
        if (json == lastWritten) return
        f.parentFile.mkdirs()
        writeAtomically(f, json, WTFClient::log)
        lastWritten = json
    }

    // ---------------------------------------------------------------- observe

    // ponytail: polls instead of hooking slot packets, and only feeds places
    // whose boxes changed. Move to slot-change events if a profile ever shows it.
    fun tick(mc: Minecraft) {
        ticks++
        if (ticks % 100 == 0) save()
        poll(mc)
        // Every tick too: a picked-up box must hand its mark over before the
        // star is drawn on the slot it landed in.
        mc.player?.let { watchGround(it, System.currentTimeMillis()) }
        if (ticks % 4 != 0) return
        // ponytail: one getBlockEntity per tracked spot per poll, cheap at a
        // few hundred spots. Block-update hooks are the upgrade if that grows.
        mc.level?.let { checkBlocksStillThere(it) }
    }

    // Every tick, so a star is on the right slot one tick after a click.
    // Hashes are cached per contents, so this is map lookups.
    private fun poll(mc: Minecraft) {
        val player = mc.player ?: return
        val now = System.currentTimeMillis()
        val inv = player.inventory
        feed(Place.Inventory, (0 until inv.containerSize).associateNotNull { it to sigOf(inv.getItem(it)) }, now)
        feed(Place.Cursor, listOfNotNull(sigOf(player.containerMenu.carried)).associateBy { 0 }, now)

        openPlace = null
        val screen = mc.gui.screen() as? AbstractContainerScreen<*>
        if (screen !is ShulkerBoxScreen) shulkerScreen = null
        if (screen == null || !WTFClient.isWorldContainer(screen)) return
        if (screen is ShulkerBoxScreen) { watchPlacedBox(screen, player.level(), now); return }
        val dim = player.level().dimension().identifier().toString()
        val place = when {
            WTFClient.openChestIsEnderChest -> Place.Ender
            else -> WTFClient.openChestPos?.takeIf { lidOpen(player.level(), it) }
                ?.let { Place.Container(dim, it.x, it.y, it.z) } ?: return
        }
        openPlace = place
        val slots = screen.menu.slots.filter { it.container !== inv }
        feed(place, slots.associateNotNull { it.containerSlot to sigOf(it.item) }, now)
    }

    // Dropped boxes (Q, death, a broken placed box) are item entities; each
    // block they lie in is a place. A ground place near the player with no box
    // entity in it any more was picked up, burnt or hoppered: feed it empty.
    // Farther away the client may just not be sent the entity, so it stays.
    // ponytail: fixed sight radius; Spigot tracks items to 32 blocks by
    // default. Read the server's real range if boxes far off go missing.
    private val groundSight = 24.0

    private fun watchGround(player: net.minecraft.world.entity.player.Player, now: Long) {
        val level = player.level() as? net.minecraft.client.multiplayer.ClientLevel ?: return
        val dim = level.dimension().identifier().toString()
        val here = HashMap<Place.Ground, MutableMap<Int, BoxSig>>()
        for (e in level.entitiesForRendering()) {
            if (e !is net.minecraft.world.entity.item.ItemEntity || e.isRemoved) continue
            val sig = sigOf(e.item) ?: continue
            val pos = e.blockPosition()
            val slots = here.getOrPut(Place.Ground(dim, pos.x, pos.y, pos.z)) { HashMap() }
            slots[slots.size] = sig
        }
        for ((place, slots) in here) feed(place, slots, now)
        val gone = sightings.all().map { it.place }.filterIsInstance<Place.Ground>().toSet()
            .filter { it.dim == dim && it !in here && player.distanceToSqr(it.x + 0.5, it.y + 0.5, it.z + 0.5) < groundSight * groundSight }
        for (place in gone) { feed(place, emptyMap(), now); lastObserved.remove(place) }
    }

    /** Placing a box moves it: the inventory poll sees it leave, this sees it arrive. */
    fun placed(level: Level, pos: BlockPos, stack: ItemStack) {
        val sig = sigOf(stack) ?: return
        feed(Place.Placed(level.dimension().identifier().toString(), pos.x, pos.y, pos.z), mapOf(0 to sig), System.currentTimeMillis())
    }

    // An open placed box is the box itself: rebuild its look from the block's
    // colour, the screen's title and the slots, every poll. Edits replace its
    // look in place, so its mark follows and nothing counts as lost.
    private fun watchPlacedBox(screen: ShulkerBoxScreen, level: Level, now: Long) {
        if (shulkerScreen !== screen) {
            shulkerScreen = screen
            shulkerPlace = WTFClient.usedShulkerPos(level)?.let {
                Place.Placed(level.dimension().identifier().toString(), it.x, it.y, it.z)
            }
        }
        val place = shulkerPlace?.takeIf { lidOpen(level, BlockPos(it.x, it.y, it.z)) } ?: return
        val box = ItemStack(level.getBlockState(BlockPos(place.x, place.y, place.z)).block.asItem())
        if (box.isEmpty) return
        val title = screen.title
        if ((title.contents as? TranslatableContents)?.key != "container.shulkerBox")
            box.set(DataComponents.CUSTOM_NAME, Component.literal(title.string))
        val inv = Minecraft.getInstance().player?.inventory ?: return
        val items = screen.menu.slots.filter { it.container !== inv }
            .sortedBy { it.containerSlot }.map { it.item.copy() }
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items))
        val after = sigOf(box) ?: return
        val before = sightings.at(place).firstOrNull()?.sig
        if (before != null && before != after && before.item == after.item && before.name == after.name) {
            sightings.contentChanged(place, before, after, now)
            lastObserved[place] = mapOf(0 to after)
        } else feed(place, mapOf(0 to after), now)
    }

    // The click only says which block the player aimed at, not that it opened:
    // a blocked chest or a plugin-cancelled one opens nothing, and the next
    // server screen (minecart, /trash, a shop) would be filed under it. A real
    // open makes the server send the open event, which swings the lid on our
    // side too. So: no lid moving, not this block's screen. Blocks without a
    // lid (hopper, dispenser, furnace) have no such signal and keep the click.
    // ponytail: someone else holding the same chest open passes this check.
    private fun lidOpen(level: Level, pos: BlockPos): Boolean = when (val be = level.getBlockEntity(pos)) {
        is ShulkerBoxBlockEntity -> be.getProgress(1f) > 0f
        is net.minecraft.world.level.block.entity.LidBlockEntity -> be.getOpenNess(1f) > 0f
        is net.minecraft.world.level.block.entity.BarrelBlockEntity ->
            level.getBlockState(pos).getValueOrElse(net.minecraft.world.level.block.BarrelBlock.OPEN, false)
        else -> true
    }

    // A chest or placed box that is no longer there takes its boxes with it.
    // Only blocks in loaded chunks: an unloaded one is just out of sight.
    private fun checkBlocksStillThere(level: Level) {
        val dim = level.dimension().identifier().toString()
        val now = System.currentTimeMillis()
        val gone = sightings.all().map { it.place }.distinct().filter { p ->
            val (d, pos) = when (p) {
                is Place.Container -> p.dim to BlockPos(p.x, p.y, p.z)
                is Place.Placed -> p.dim to BlockPos(p.x, p.y, p.z)
                else -> return@filter false
            }
            if (d != dim || !level.isLoaded(pos)) return@filter false
            val be = level.getBlockEntity(pos)
            if (p is Place.Placed) be !is ShulkerBoxBlockEntity else be !is BaseContainerBlockEntity
        }
        for (p in gone) feed(p, emptyMap(), now)
    }

    private fun feed(place: Place, slots: Map<Int, BoxSig>, now: Long) {
        if (lastObserved[place] == slots) return
        lastObserved[place] = slots
        sightings.observe(place, slots, now)
        if (legacySigs.isNotEmpty()) {
            // Each box seen settles one 2.x record of its look.
            val done = slots.values.mapNotNull { sig -> legacySigs.entries.firstOrNull { it.value == sig }?.key?.also { legacySigs.remove(it) } }
            if (done.isNotEmpty()) WTFClient.dropLegacy(done)
        }
    }

    /** 2.x records not yet matched by a box 3.0 saw, by 2.x id. */
    private val legacySigs = HashMap<String, BoxSig>()

    private inline fun <T> Iterable<T>.associateNotNull(f: (T) -> Pair<Int, BoxSig?>): Map<Int, BoxSig> {
        val out = LinkedHashMap<Int, BoxSig>()
        for (t in this) { val (k, v) = f(t); if (v != null) out[k] = v }
        return out
    }
}
