package dev.matt.wtf.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

// 3.0 box list (approved mock: .scratch/ui-mock.html). Greys and one gold
// accent. Groups by place, nearest open, the rest folded with count + age.
// Every frame rebuilds its click targets from what it drew, so drawing and
// clicking can never disagree about where a row is.
class BoxListScreen : Screen(Component.literal("WTF")) {
    private companion object {
        const val PANEL = 0xFF202125.toInt()
        const val RAISED = 0xFF2A2B30.toInt()
        const val LINE = 0xFF34363C.toInt()
        const val FIELD = 0xFF111214.toInt()
        const val LIST_BG = 0xFF16171A.toInt()
        const val TEXT = 0xFFE4E4E6.toInt()
        const val DIM = 0xFF8D8F96.toInt()
        const val FAINT = 0xFF5D5F66.toInt()
        const val ACCENT = 0xFFE2B443.toInt()
        const val TOP_H = 20
        const val FOOT_H = 13
        const val HEAD_H = 13
        const val SECTION_H = 13
        const val INDENT = 8
        const val ROW_H = 16
        const val FOLD_AFTER = 6
        const val SLOT = 18
        const val SLIDER_W = 44
    }

    // UI text uses the bundled font wtf:ui (assets/wtf/font/ui.json).
    private val uiFont = FontDescription.Resource(Identifier.fromNamespaceAndPath("wtf", "ui"))
    private val boldFont = FontDescription.Resource(Identifier.fromNamespaceAndPath("wtf", "ui_bold"))
    // Bold for what you scan for (names, titles, keys); Regular for the rest.
    private fun ui(s: String, bold: Boolean = false): Component =
        Component.literal(s).withStyle { it.withFont(if (bold) boldFont else uiFont) }
    // Readable on the dark panel and on bright sky behind see-through: a
    // soft 1px shadow, and grey text lifts toward white as see-through goes
    // up (light text on a dark shadow reads on anything, like vanilla's HUD).
    private fun txt(g: GuiGraphicsExtractor, s: String, x: Int, y: Int, color: Int, bold: Boolean = false) {
        val c = ui(s, bold)
        val lift = WTFClient.getSeeThrough() * 0.6f
        fun up(ch: Int) = ch + ((0xFF - ch) * lift).toInt()
        val col = (color and 0xFF000000.toInt()) or (up(color shr 16 and 0xFF) shl 16) or
            (up(color shr 8 and 0xFF) shl 8) or up(color and 0xFF)
        g.text(font, c, x + 1, y + 1, ((color ushr 24) * 0x88 / 0xFF) shl 24, false)
        g.text(font, c, x, y, col, false)
    }
    private fun tw(s: String, bold: Boolean = false) = font.width(ui(s, bold))
    private fun clip(s: String, max: Int, bold: Boolean = false): String =
        if (tw(s, bold) <= max) s else font.substrByWidth(ui(s, bold), (max - tw("…", bold)).coerceAtLeast(0)).string + "…"

    // A 5px pixel chevron: crisper than ▾/▸ at this size.
    private fun chevron(g: GuiGraphicsExtractor, x: Int, y: Int, open: Boolean, color: Int) {
        for (i in 0..2) {
            if (open) g.fill(x + i, y + i + 1, x + 5 - i, y + i + 2, color)
            else g.fill(x + i + 1, y + i, x + i + 2, y + 5 - i, color)
        }
    }

    private class Hit(val x0: Int, val y0: Int, val x1: Int, val y1: Int, val onClick: () -> Unit)

    private var search: EditBox? = null
    private var query = ""
    private val opened = HashMap<String, Boolean>()
    private val showAll = HashSet<String>()
    private var pendingDelete: Sighting? = null // the box whose Delete was clicked once
    private val foldedSections = HashSet<String>() // "WITH YOU" / "IN THE WORLD" folded shut
    private fun sectionOpen(sec: String?) = sec == null || query.isNotEmpty() || sec !in foldedSections
    // A row is a look plus marked-or-not in one place: twins can split over two rows.
    private data class RowId(val place: String, val sig: BoxSig, val marked: Boolean)
    private fun idOf(k: String, row: BoxRow) = RowId(k, row.sig, row.first.marked)
    private fun BoxGroup.rowFor(id: RowId) = rows.firstOrNull { it.sig == id.sig && it.first.marked == id.marked }
    private var selected: RowId? = null
    private var hovered: Sighting? = null
    private var scroll = 0
    private var listContentH = 0
    private var hits = listOf<Hit>()
    private var swallowChar = false
    private var dragging = false
    // List scrollbar, for when the wheel is broken or missing: drag the thumb
    // or click the track. Geometry is from the last frame.
    private var barDrag = false
    private var barTop = 0
    private var barH = 0
    private var thumbH = 0
    private var maxScroll = 0
    private var clickX = 0.0 // where the click being handled landed
    private var clickY = 0.0
    private var sliderX0 = 0
    private var sliderX1 = 0
    private val itemNames = HashMap<BoxSig, String>()
    // Same reason as the 2.x screen: the key that opened us still has a char
    // event in flight, which would type itself into the search box.
    private val ignoreCharsUntil = System.currentTimeMillis() + 150

    // Window rect, centred, capped so it reads as a panel on big screens.
    private val wx get() = (width - ww) / 2
    private val wy get() = (height - wh) / 2
    private val ww get() = (width - 16).coerceAtMost(560)
    private val wh get() = (height - 16).coerceAtMost(340)
    private val listW get() = (ww * 0.38f).toInt().coerceIn(150, 210)

    override fun init() {
        val fx = 8 + tw("WTF", true) + 12
        val field = EditBox(font, wx + fx, wy + 6, ww - fx - 135, 10, Component.literal("Search"))
        field.setBordered(false)
        field.setTextColor(TEXT)
        field.value = query
        field.setResponder { query = it.trim().lowercase(); scroll = 0 }
        addRenderableWidget(field)
        setInitialFocus(field)
        search = field
    }

    override fun isPauseScreen() = false

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (WTFClient.getSeeThrough() == 0f) super.extractBackground(graphics, mouseX, mouseY, delta)
    }

    // ---------------------------------------------------------------- data

    private fun key(p: Place?) = p?.toString() ?: "lost"

    private fun matches(sig: BoxSig): Boolean {
        if (query.isEmpty()) return true
        if (displayName(sig).lowercase().contains(query)) return true
        return itemNames.getOrPut(sig) {
            BoxObserver.contentsOf(sig).filter { !it.isEmpty }.joinToString(" ") {
                it.hoverName.string.lowercase() + " " + BuiltInRegistries.ITEM.getKey(it.item).path
            }
        }.contains(query)
    }

    private fun displayName(sig: BoxSig) =
        sig.name.ifEmpty { BoxObserver.stackOf(sig).hoverName.string.ifEmpty { "Shulker Box" } }

    private fun groups(): List<BoxGroup> {
        val player = Minecraft.getInstance().player
        val here = player?.level()?.dimension()?.identifier()?.toString()
        val s = BoxObserver.sightings
        val all = groupSightings(s.all(), s.notSeenLately()) { p ->
            val (dim, pos) = posOf(p) ?: return@groupSightings null
            if (dim != here || player == null) null else pos.distToCenterSqr(player.position())
        }
        val all2 = WTFClient.getShowAllBoxes()
        if (query.isEmpty() && all2) return all
        return all.mapNotNull { g ->
            g.copy(rows = g.rows.filter { (all2 || it.first.marked) && matches(it.sig) }).takeIf { it.rows.isNotEmpty() }
        }
    }

    private fun posOf(p: Place?): Pair<String, BlockPos>? = when (p) {
        is Place.Container -> p.dim to BlockPos(p.x, p.y, p.z)
        is Place.Placed -> p.dim to BlockPos(p.x, p.y, p.z)
        is Place.Ground -> p.dim to BlockPos(p.x, p.y, p.z)
        else -> null
    }

    private fun isOpen(g: BoxGroup, index: Int, firstWorld: Int): Boolean =
        query.isNotEmpty() || opened[key(g.place)] ?: (g.place is Place.Inventory || g.place is Place.Cursor ||
            g.place is Place.Ender || index == firstWorld)

    // The block's own name (Barrel, Hopper, ...) when it is loaded here, else "Chest".
    private fun containerName(p: Place.Container, here: String?): String {
        val level = Minecraft.getInstance().level ?: return "Chest"
        val pos = BlockPos(p.x, p.y, p.z)
        if (p.dim != here || !level.isLoaded(pos)) return "Chest"
        val state = level.getBlockState(pos)
        return if (state.isAir) "Chest" else state.block.name.string
    }

    private fun posText(dim: String, x: Int, y: Int, z: Int): String {
        val player = Minecraft.getInstance().player
        val here = player?.level()?.dimension()?.identifier()?.toString()
        if (dim != here || player == null) return "$x $y $z · " + dim.substringAfter(':').replace("the_", "")
        val d = Math.sqrt(player.distanceToSqr(x + 0.5, y + 0.5, z + 0.5)).toInt()
        return "$x $y $z · ${d}m"
    }

    private fun solo(gr: BoxGroup) = gr.place is Place.Placed && gr.rows.size == 1

    private fun section(p: Place?): String? = when (p) {
        Place.Inventory, Place.Cursor, Place.Ender -> "WITH YOU"
        null -> null
        else -> "IN THE WORLD"
    }

    /** What kind of place, in plain words: the part to read first. */
    private fun kindText(p: Place?): String = when (p) {
        Place.Inventory -> "Inventory"
        Place.Cursor -> "On cursor"
        Place.Ender -> "Ender chest"
        is Place.Ground -> "On the ground"
        is Place.Container -> containerName(p, Minecraft.getInstance().player?.level()?.dimension()?.identifier()?.toString())
        is Place.Placed -> "Placed box"
        null -> "Not seen lately"
    }

    /** Where exactly, faint after the kind; null for places that are just "yours". */
    private fun headText(p: Place?): String? = when (p) {
        is Place.Ground -> posText(p.dim, p.x, p.y, p.z)
        is Place.Container -> posText(p.dim, p.x, p.y, p.z)
        is Place.Placed -> posText(p.dim, p.x, p.y, p.z)
        else -> null
    }

    // The block itself as a 10px icon (chest, barrel, the placed box's colour).
    private fun headIcon(p: Place?): ItemStack? {
        if (p == Place.Ender) return ItemStack(net.minecraft.world.item.Items.ENDER_CHEST)
        val (dim, pos) = when (p) {
            is Place.Container -> p.dim to BlockPos(p.x, p.y, p.z)
            is Place.Placed -> p.dim to BlockPos(p.x, p.y, p.z)
            else -> return null
        }
        val level = Minecraft.getInstance().level
        val loaded = level != null && level.dimension().identifier().toString() == dim && level.isLoaded(pos)
        val item = if (loaded) level!!.getBlockState(pos).block.asItem() else net.minecraft.world.item.Items.AIR
        return ItemStack(if (item == net.minecraft.world.item.Items.AIR) {
            if (p is Place.Placed) net.minecraft.world.item.Items.SHULKER_BOX else net.minecraft.world.item.Items.CHEST
        } else item)
    }

    private fun title(p: Place?): String {
        val here = Minecraft.getInstance().player?.level()?.dimension()?.identifier()?.toString()
        fun where(dim: String, x: Int, y: Int, z: Int) =
            "$x $y $z" + if (dim != here) " · " + dim.substringAfter(':').replace("the_", "") else ""
        return when (p) {
            Place.Inventory -> "Inventory"
            Place.Cursor -> "On cursor"
            Place.Ender -> "Ender chest"
            is Place.Ground -> "On the ground  " + where(p.dim, p.x, p.y, p.z)
            is Place.Container -> containerName(p, here) + "  " + where(p.dim, p.x, p.y, p.z)
            is Place.Placed -> "Placed  " + where(p.dim, p.x, p.y, p.z)
            null -> "Not seen lately"
        }
    }

    private fun ago(t: Long): String {
        val s = (System.currentTimeMillis() - t) / 1000
        return when {
            s < 60 -> "now"
            s < 3600 -> "${s / 60} min"
            s < 86400 -> "${s / 3600} h"
            else -> (s / 86400).let { if (it == 1L) "1 day" else "$it days" }
        }
    }

    // ---------------------------------------------------------------- draw

    override fun extractRenderState(g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val see = WTFClient.getSeeThrough()
        // Max see-through stops at 0x40 alpha: past that the list's own text
        // loses to whatever is behind it.
        val alpha = (0xF2 - see * (0xF2 - 0x40)).toInt()
        fun a(c: Int) = (alpha shl 24) or (c and 0xFFFFFF)
        val hitList = ArrayList<Hit>()
        val x0 = wx; val y0 = wy; val x1 = wx + ww; val y1 = wy + wh

        // frame
        g.fill(x0, y0, x1, y1, a(0x18191C))
        g.outline(x0 - 1, y0 - 1, ww + 2, wh + 2, LINE)
        g.fill(x0, y0, x1, y0 + TOP_H, a(PANEL))
        g.fill(x0, y0 + TOP_H, x1, y0 + TOP_H + 1, LINE)
        g.fill(x0, y1 - FOOT_H, x1, y1, a(PANEL))
        g.fill(x0, y1 - FOOT_H - 1, x1, y1 - FOOT_H, LINE)
        // The list is always solid, like the search field: see-through fades
        // the frame and detail side only, never the rows you are reading.
        g.fill(x0, y0 + TOP_H + 1, x0 + listW, y1 - FOOT_H - 1, LIST_BG)
        g.fill(x0 + listW, y0 + TOP_H + 1, x0 + listW + 1, y1 - FOOT_H - 1, LINE)

        // top bar: title, search, count, see-through slider
        txt(g, "WTF", x0 + 8, y0 + 6, ACCENT, true)
        val field = search!!
        g.fill(field.x - 4, y0 + 4, field.x + field.width + 2, y0 + TOP_H - 4, FIELD)
        g.outline(field.x - 4, y0 + 4, field.width + 6, TOP_H - 8, LINE)
        // EditBox hides its own hint while focused, and this one always is.
        if (field.value.isEmpty()) g.text(font, "Search boxes or items…", field.x, field.y, FAINT, false)
        val seen = BoxObserver.sightings.all()
        val everySeen = WTFClient.getShowAllBoxes()
        val total = if (everySeen) seen.size else seen.count { it.marked }
        val countText = if (everySeen) "$total box" + (if (total == 1) "" else "es") else "$total marked"
        sliderX0 = x1 - 8 - SLIDER_W; sliderX1 = x1 - 8
        val iconX = sliderX0 - 11
        g.text(font, "◐", iconX, y0 + 6, if (see > 0f) ACCENT else DIM, false)
        txt(g, countText, iconX - 8 - tw(countText), y0 + 6, DIM)
        val midY = y0 + TOP_H / 2
        val knobX = sliderX0 + (see * SLIDER_W).toInt()
        g.fill(sliderX0, midY - 1, sliderX1, midY + 1, LINE)
        g.fill(sliderX0, midY - 1, knobX, midY + 1, ACCENT)
        val seeHover = dragging || (mouseX in iconX until sliderX1 + 2 && mouseY in y0 + 3 until y0 + TOP_H - 3)
        g.fill(knobX - 2, midY - 4, knobX + 2, midY + 4, if (seeHover) 0xFFF0C65A.toInt() else ACCENT)
        hitList += Hit(sliderX0 - 3, y0 + 3, sliderX1 + 3, y0 + TOP_H - 3) { dragging = true; dragTo(clickX) }
        hitList += Hit(iconX, y0 + 3, sliderX0 - 3, y0 + TOP_H - 3) {
            WTFClient.setSeeThrough(if (see > 0f) 0f else 0.5f)
        }
        if (seeHover) g.setTooltipForNextFrame(font, Component.literal(
            if (see == 0f) "See-through: off" else "See-through: ${(see * 100).toInt()}%"), mouseX, mouseY)

        // list
        val gs = groups()
        val firstWorld = gs.indexOfFirst { it.place != null && it.place !is Place.Inventory && it.place !is Place.Cursor && it.place !is Place.Ender }
        val lx = x0; val ly = y0 + TOP_H + 1; val lw = listW; val lh = wh - TOP_H - FOOT_H - 2
        hovered = null
        if (selected == null || gs.none { gr -> key(gr.place) == selected!!.place && gr.rowFor(selected!!) != null }) {
            selected = gs.firstOrNull { it.rows.isNotEmpty() }?.let { idOf(key(it.place), it.rows.first()) }
        }
        // Fold long groups only when everything open would not fit anyway.
        val fullH = 3 + gs.map { section(it.place) }.distinct().count { it != null } * SECTION_H +
            gs.withIndex().filter { sectionOpen(section(it.value.place)) }
                .sumOf { (i, gr) -> if (solo(gr)) ROW_H + 2 else HEAD_H + 2 + if (isOpen(gr, i, firstWorld)) gr.rows.size * ROW_H else 0 }
        val roomForAll = fullH <= lh
        g.enableScissor(lx, ly, lx + lw, ly + lh)
        var y = ly + 3 - scroll
        fun visible(top: Int, h: Int) = top + h > ly && top < ly + lh
        var lastSection: String? = null
        for ((i, gr) in gs.withIndex()) {
            val k = key(gr.place)
            val open = isOpen(gr, i, firstWorld)
            // Where it is, first: a faint label over the groups on you and in the world.
            val sec = section(gr.place)
            if (sec != null && sec != lastSection) {
                // Folds like a group: chevron, click anywhere on the row.
                if (visible(y, SECTION_H)) {
                    val secOpen = sectionOpen(sec)
                    val count = "${gs.filter { section(it.place) == sec }.sumOf { it.boxes }}"
                    val cw = tw(count)
                    val sy = y
                    if (mouseY in sy until sy + SECTION_H && mouseX in lx until lx + lw && mouseY in ly until ly + lh)
                        g.fill(lx, sy, lx + lw, sy + SECTION_H, 0x18FFFFFF)
                    chevron(g, lx + 7, y + 5, secOpen, FAINT)
                    txt(g, sec, lx + 15, y + 4, FAINT, true)
                    g.fill(lx + 19 + tw(sec, true), y + 8, lx + lw - 10 - cw, y + 9, LINE)
                    txt(g, count, lx + lw - 6 - cw, y + 4, FAINT)
                    hitList += Hit(lx, maxOf(sy, ly), lx + lw, minOf(sy + SECTION_H, ly + lh)) {
                        if (!foldedSections.remove(sec)) foldedSections += sec
                    }
                }
                y += SECTION_H
            }
            lastSection = sec
            if (!sectionOpen(sec)) continue
            // Groups sit one step in from their section, rows with them: a tree.
            val ind = if (sec != null) INDENT else 0
            val gx = lx + ind
            // A placed box is its own place: one row with where it is, no header over it.
            if (solo(gr)) {
                val p = gr.place as Place.Placed
                if (visible(y, ROW_H)) drawRow(g, gr.rows[0], k, false, gx, y, lw - ind, mouseX, mouseY, ly, lh, hitList, posText(p.dim, p.x, p.y, p.z))
                y += ROW_H + 2
                continue
            }
            if (visible(y, HEAD_H)) {
                if (i > 0 && !open) g.fill(lx, y - 1, lx + lw, y, 0xFF24252A.toInt())
                // Small: a block icon and where, not a word that says "chest".
                // Just the count: "seen X ago" is in the detail, the place matters more here.
                val right = "${gr.boxes}"
                val rw = tw(right)
                chevron(g, gx + 7, y + 4, open, DIM)
                var hx = gx + 15
                headIcon(gr.place)?.let { small(g, it, hx, y + 1, 10); hx += 13 }
                val kind = kindText(gr.place)
                val kw = tw(kind)
                txt(g, kind, hx, y + 3, TEXT)
                headText(gr.place)?.let { txt(g, clip(it, lx + lw - rw - 14 - hx - kw), hx + kw + 5, y + 3, FAINT) }
                txt(g, right, lx + lw - 6 - rw, y + 3, FAINT)
                val yy = y
                if (mouseY in yy until yy + HEAD_H && mouseX in lx until lx + lw && mouseY in ly until ly + lh)
                    g.fill(lx, yy, lx + lw, yy + HEAD_H, 0x18FFFFFF)
                hitList += Hit(lx, maxOf(yy, ly), lx + lw, minOf(yy + HEAD_H, ly + lh)) { opened[k] = !open }
            }
            y += HEAD_H
            if (!open) continue
            val folded = !roomForAll && k !in showAll && query.isEmpty() && gr.rows.size > FOLD_AFTER + 1
            val rows = if (folded) gr.rows.take(FOLD_AFTER) else gr.rows
            // Inside a container: one step further in, hung off a guide line from its
            // chevron, so they never read like the placed boxes next to the header.
            val cx = gx + INDENT
            // Under the chevron's tip; a selected row's accent bar covers it, not beside it.
            val rowsH = (rows.size + if (folded) 1 else 0) * ROW_H
            g.fill(gx + 9, y, gx + 10, y + rowsH - 3, 0xFF4A4C54.toInt())
            for (row in rows) {
                if (visible(y, ROW_H)) drawRow(g, row, k, gr.place == null, cx, y, lw - ind - INDENT, mouseX, mouseY, ly, lh, hitList)
                y += ROW_H
            }
            if (folded) {
                if (visible(y, ROW_H)) {
                    txt(g, "+ ${gr.rows.size - FOLD_AFTER} more", cx + 12, y + 4, DIM)
                    hitList += Hit(lx, maxOf(y, ly), lx + lw, minOf(y + ROW_H, ly + lh)) { showAll += k }
                }
                y += ROW_H
            }
            y += 2
        }
        if (gs.isEmpty()) {
            val msg = when {
                query.isNotEmpty() -> "Nothing matches."
                !WTFClient.getShowAllBoxes() && BoxObserver.sightings.all().isNotEmpty() -> "No marked boxes yet."
                else -> "No boxes seen yet. Open a chest."
            }
            txt(g, msg, lx + 10, ly + 8, FAINT)
        }
        g.disableScissor()
        listContentH = y + scroll - ly
        maxScroll = (listContentH - lh).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)
        if (maxScroll > 0) {
            barTop = ly; barH = lh
            thumbH = (lh * lh / listContentH).coerceAtLeast(14)
            val bx = lx + lw - 4
            val ty = barTop + (barH - thumbH) * scroll / maxScroll
            val over = barDrag || (mouseX in bx - 3 until lx + lw && mouseY in ly until ly + lh)
            g.fill(bx, ly, bx + 3, ly + lh, LINE)
            g.fill(bx, ty, bx + 3, ty + thumbH, if (over) TEXT else DIM)
            hitList += Hit(bx - 3, ly, lx + lw, ly + lh) { barDrag = true; scrollTo(clickY) }
        }

        // detail
        val sel = selected
        val gr = sel?.let { s -> gs.firstOrNull { key(it.place) == s.place } }
        val row = gr?.rowFor(sel!!)
        if (row != null) drawDetail(g, gr, row, x0 + listW + 1, y0 + TOP_H + 1, mouseX, mouseY, hitList)

        // footer
        var fx = x0 + 8
        val fy = y1 - FOOT_H + 3
        // Right hint first, then left ones in priority order while they fit:
        // on a narrow window (big GUI scale) the least useful go, none overlap.
        fun hintW(k: String, v: String) = tw(k, true) + 4 + tw(v)
        fun drawHint(k: String, v: String, at: Int) {
            txt(g, k, at, fy, DIM, true)
            txt(g, v, at + tw(k, true) + 4, fy, FAINT)
        }
        var limit = x1 - 8
        WTFClient.getToggleHappyKeyDisplayName()?.let { k ->
            val w = hintW(k, "mark hovered box")
            if (w < x1 - fx - 8) { limit = x1 - 8 - w; drawHint(k, "mark hovered box", limit) }
        }
        val left = listOfNotNull(
            "Click" to "select",
            WTFClient.keyDisplayName(WTFClient.locateKeyBinding)?.let { it to "locate" },
            "Type" to "to search, items too",
        )
        for ((k, v) in left) {
            val w = hintW(k, v)
            if (fx + w > limit - 10) break
            drawHint(k, v, fx)
            fx += w + 14
        }

        hits = hitList
        super.extractRenderState(g, mouseX, mouseY, delta)
    }

    private fun drawRow(
        g: GuiGraphicsExtractor, row: BoxRow, k: String, lost: Boolean, x: Int, y: Int, w: Int,
        mouseX: Int, mouseY: Int, clipY: Int, clipH: Int, hitList: MutableList<Hit>, where: String? = null,
    ) {
        val isSel = selected == idOf(k, row)
        val isHover = mouseX in x until x + w && mouseY in y until y + ROW_H && mouseY in clipY until clipY + clipH
        if (isSel) {
            g.fill(x, y, x + w, y + ROW_H, RAISED)
            g.fill(x, y + 2, x + 2, y + ROW_H - 2, ACCENT)
        } else if (isHover) g.fill(x, y, x + w, y + ROW_H, 0x14FFFFFF)
        if (isHover) hovered = row.first

        // The real item icon, as in the inventory (resource packs included).
        g.item(BoxObserver.stackOf(row.sig), x + 10, y)
        val unnamed = row.sig.name.isEmpty()
        val color = when { lost -> FAINT; unnamed -> DIM; else -> TEXT }

        // peek: the three most plentiful kinds inside, right-aligned
        val peek = BoxObserver.contentsOf(row.sig).filter { !it.isEmpty }
            .groupBy { it.item }.entries.sortedByDescending { e -> e.value.sumOf { it.count } }
            .take(3).map { it.value.first() }
        val peekW = peek.size * 11
        var nameX = x + 30
        val twin = if (row.count > 1) " ×${row.count}" else ""
        val markW = if (row.first.marked) 7 else 0
        // Where it is wins over the name: the name gets clipped first.
        val whereW = where?.let { tw(it) + 5 } ?: 0
        val room = (w - 30 - 8 - peekW - tw(twin) - markW - 4 - whereW).coerceAtLeast(30)
        val name = clip(displayName(row.sig), room, true)
        txt(g, name, nameX, y + 4, color, true)
        nameX += tw(name, true)
        if (twin.isNotEmpty()) { txt(g, twin, nameX, y + 4, FAINT); nameX += tw(twin) }
        if (markW > 0) g.fill(nameX + 3, y + 7, nameX + 6, y + 10, ACCENT)
        where?.let {
            val wx = nameX + markW + 5
            val left = x + w - 8 - peekW - 4 - wx
            if (left > 20) txt(g, clip(it, left), wx, y + 4, FAINT)
        }
        peek.forEachIndexed { i, it -> small(g, it, x + w - 8 - peekW + i * 11, y + 3, 10) }

        hitList += Hit(x, maxOf(y, clipY), x + w, minOf(y + ROW_H, clipY + clipH)) { selected = idOf(k, row); pendingDelete = null }
    }

    private fun drawDetail(
        g: GuiGraphicsExtractor, gr: BoxGroup, row: BoxRow, px: Int, py: Int,
        mouseX: Int, mouseY: Int, hitList: MutableList<Hit>,
    ) {
        val x = px + 12
        var y = py + 10
        val sig = row.sig
        g.item(BoxObserver.stackOf(sig), x, y)
        txt(g, displayName(sig), x + 22, y + 4, if (sig.name.isEmpty()) DIM else TEXT, true)
        y += 22

        val placeText = when (val p = gr.place) {
            null -> "Last seen: " + title(row.first.place)
            Place.Inventory, Place.Ender, Place.Cursor -> title(p)
            else -> title(p).replace("  ", " at ")
        }
        val slotText = if (gr.place == Place.Cursor || gr.place == null || gr.place is Place.Placed) "" else ", slot ${row.first.slot + 1}"
        val twins = if (row.count > 1) " · ×${row.count} here" else ""
        txt(g, "$placeText$slotText$twins", x, y, DIM)
        y += 11
        val seen = "seen "; val agoText = ago(row.first.seenAt).let { if (it == "now") "just now" else "$it ago" }
        txt(g, seen, x, y, DIM)
        txt(g, agoText, x + tw(seen), y, TEXT)
        y += 11
        val items = BoxObserver.contentsOf(sig)
        val kinds = items.filter { !it.isEmpty }.map { it.item }.distinct().size
        val count = items.sumOf { it.count }
        txt(g, if (count == 0) "Empty" else "$kinds kind${if (kinds == 1) "" else "s"}, $count items", x, y, DIM)
        y += 15

        // vanilla-looking 9x3 container
        val gw = 9 * SLOT + 8; val gh = 3 * SLOT + 8
        g.fill(x, y, x + gw, y + gh, 0xFFC6C6C6.toInt())
        g.fill(x, y, x + gw - 1, y + 1, 0xFFFFFFFF.toInt()); g.fill(x, y, x + 1, y + gh - 1, 0xFFFFFFFF.toInt())
        g.fill(x + 1, y + gh - 1, x + gw, y + gh, 0xFF555555.toInt()); g.fill(x + gw - 1, y + 1, x + gw, y + gh, 0xFF555555.toInt())
        for (i in 0 until 27) {
            val sx = x + 4 + (i % 9) * SLOT; val sy = y + 4 + (i / 9) * SLOT
            g.fill(sx, sy, sx + SLOT, sy + SLOT, 0xFF8B8B8B.toInt())
            g.fill(sx, sy, sx + SLOT - 1, sy + 1, 0xFF373737.toInt()); g.fill(sx, sy, sx + 1, sy + SLOT - 1, 0xFF373737.toInt())
            g.fill(sx + 1, sy + SLOT - 1, sx + SLOT, sy + SLOT, 0xFFFFFFFF.toInt()); g.fill(sx + SLOT - 1, sy + 1, sx + SLOT, sy + SLOT, 0xFFFFFFFF.toInt())
            val it = items.getOrNull(i) ?: continue
            if (it.isEmpty) continue
            if (query.isNotEmpty() && (it.hoverName.string.lowercase().contains(query) ||
                    BuiltInRegistries.ITEM.getKey(it.item).path.contains(query)))
                g.fill(sx + 1, sy + 1, sx + SLOT - 1, sy + SLOT - 1, 0x80E2B443.toInt())
            g.item(it, sx + 1, sy + 1)
            g.itemDecorations(font, it, sx + 1, sy + 1)
            if (mouseX in sx until sx + SLOT && mouseY in sy until sy + SLOT) g.setTooltipForNextFrame(font, it, mouseX, mouseY)
        }
        y += gh + 8

        // buttons
        val pos = posOf(gr.place ?: row.first.place)
        val marked = row.first.marked
        var bx = x
        fun button(label: String, primary: Boolean, enabled: Boolean, action: () -> Unit) {
            val w = tw(label, true) + 16
            val hover = enabled && mouseX in bx until bx + w && mouseY in y until y + 15
            val bg = when { !enabled -> RAISED; primary -> if (hover) 0xFFF0C65A.toInt() else ACCENT; hover -> LINE; else -> RAISED }
            g.fill(bx, y, bx + w, y + 15, bg)
            if (!primary || !enabled) g.outline(bx, y, w, 15, LINE)
            txt(g, label, bx + 8, y + 4, when { !enabled -> FAINT; primary -> 0xFF1A1A1A.toInt(); else -> TEXT }, true)
            if (enabled) hitList += Hit(bx, y, bx + w, y + 15, action)
            bx += w + 5
        }
        button("Locate", true, pos != null) { locate() }
        button(if (marked) "Unmark" else "Mark", false, true) {
            BoxObserver.sightings.toggle(row.first)?.let { now -> selected = selected?.copy(marked = now) }
        }
        // Marked only: unmarking already takes the box off the list, so Delete is the same button twice.
        if (!WTFClient.getShowAllBoxes()) return
        // Second click confirms, as in 2.x.
        val confirming = pendingDelete == row.first
        button(if (confirming) "Click again to delete" else "Delete", false, true) {
            if (confirming) {
                BoxObserver.forget(row.first); pendingDelete = null; selected = null
                // The compass pointed at this place: stop once nothing is left there.
                val k = key(gr.place)
                val left = gr.place?.let { BoxObserver.sightings.at(it) } ?: BoxObserver.sightings.notSeenLately()
                if (WTFClient.getLocateTarget()?.uuid == "box:$k" && left.isEmpty())
                    WTFClient.clearLocateTarget()
            }
            else pendingDelete = row.first
        }
    }

    private fun small(g: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int, size: Int) {
        val pose = g.pose()
        pose.pushMatrix()
        pose.translate(x.toFloat(), y.toFloat())
        pose.scale(size / 16f)
        g.item(stack, 0, 0)
        pose.popMatrix()
    }

    private fun locate() {
        val sel = selected ?: return
        val k = sel.place
        val gr = groups().firstOrNull { key(it.place) == k } ?: return
        val row = gr.rowFor(sel) ?: return
        val (dim, pos) = posOf(gr.place ?: row.first.place) ?: return
        WTFClient.locateAt("box:$k", dim, pos)
        onClose()
    }

    // ---------------------------------------------------------------- input

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            val mx = event.x.toInt(); val my = event.y.toInt()
            clickX = event.x
            clickY = event.y
            hits.lastOrNull { mx in it.x0 until it.x1 && my in it.y0 until it.y1 }?.let { it.onClick(); return true }
        }
        return super.mouseClicked(event, doubleClick)
    }

    // The thumb's centre follows the mouse.
    private fun scrollTo(mouseY: Double) {
        val span = (barH - thumbH).coerceAtLeast(1)
        scroll = (((mouseY - barTop - thumbH / 2.0) / span) * maxScroll).toInt().coerceIn(0, maxScroll)
    }

    private fun dragTo(mouseX: Double) {
        val v = ((mouseX - sliderX0) / (sliderX1 - sliderX0)).toFloat().coerceIn(0f, 1f)
        // Snap the ends so "solid" and "max" are easy to hit exactly.
        WTFClient.setSeeThrough(if (v < 0.04f) 0f else if (v > 0.96f) 1f else v, save = false)
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (dragging) { dragTo(event.x); return true }
        if (barDrag) { scrollTo(event.y); return true }
        return super.mouseDragged(event, dx, dy)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging) { dragging = false; WTFClient.setSeeThrough(WTFClient.getSeeThrough()); return true }
        if (barDrag) { barDrag = false; return true }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, h: Double, v: Double): Boolean {
        if (mouseX < wx + listW) { scroll = (scroll - (v * ROW_H).toInt()).coerceAtLeast(0); return true }
        return super.mouseScrolled(mouseX, mouseY, h, v)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (WTFClient.locateKeyBinding?.matches(event) == true) { locate(); return true }
        val page = (barH - ROW_H).coerceAtLeast(ROW_H)
        when (event.key()) {
            com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN -> { scroll = (scroll + page).coerceAtMost(maxScroll); return true }
            com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP -> { scroll = (scroll - page).coerceAtLeast(0); return true }
        }
        val h = hovered
        if (h != null && WTFClient.toggleHappyKeyBinding?.matches(event) == true) {
            BoxObserver.sightings.toggle(h)
            swallowChar = true
            return true
        }
        return super.keyPressed(event)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (swallowChar) { swallowChar = false; return true }
        if (System.currentTimeMillis() < ignoreCharsUntil) return true
        return super.charTyped(event)
    }
}
