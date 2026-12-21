package dev.matt.wtf.client

// 3.0 tracking core. Pure: no Minecraft types, so it runs under plain JUnit.
//
// The mod never knows where a box *is*, only where it was last *seen*. Every
// observation of a place (inventory, ender chest, a chest at a pos, a placed
// box, ...) replaces everything previously believed about that place. That
// one rule is what kills ghosts: a box can't linger in an ender chest that was
// just seen without it.
//
// A box that leaves a place without turning up anywhere else goes to "Not seen
// lately" with the place it was last in. Moves are seen as a departure from one
// place and an arrival in another, in either order and usually a few ms apart
// (chest slot packet vs inventory slot packet), so an arrival with no matching
// lost box is held as "surplus" for MOVE_WINDOW_MS and cancels a departure that
// follows it.

sealed interface Place {
    data object Inventory : Place
    data object Ender : Place
    data object Cursor : Place
    data class Ground(val dim: String, val x: Int, val y: Int, val z: Int) : Place
    data class Container(val dim: String, val x: Int, val y: Int, val z: Int) : Place
    data class Placed(val dim: String, val x: Int, val y: Int, val z: Int) : Place
}

/** What a box looks like: item type (colour), custom name, contents with counts. */
data class BoxSig(val item: String, val name: String, val contents: String)

/** [marked] belongs to this one box and travels with it, so twins can differ. */
data class Sighting(val place: Place, val slot: Int, val sig: BoxSig, val seenAt: Long, val marked: Boolean = false)

class Sightings {
    companion object {
        const val MOVE_WINDOW_MS = 2_000L
    }

    private val places = HashMap<Place, List<Sighting>>()
    private val lost = ArrayList<Sighting>()
    private data class Arrival(val place: Place, val slot: Int, val sig: BoxSig, val at: Long)
    private val surplus = ArrayList<Arrival>() // arrivals no departure explains yet
    /** Marks with no box yet (2.x marks, older saves): each lands on one box of that look. */
    val pendingMarks = ArrayList<BoxSig>()

    // Twins look alike, so which one is which is a best guess: a box still in
    // its slot is the same box; one that left a place and one that turned up
    // elsewhere are the same box. Its mark goes where the guess goes.
    fun observe(place: Place, slots: Map<Int, BoxSig>, now: Long) {
        surplus.removeAll { now - it.at > MOVE_WINDOW_MS }
        val old = places[place].orEmpty().toMutableList()
        val after = ArrayList<Sighting>()
        val fresh = ArrayList<Pair<Int, BoxSig>>()
        for ((slot, sig) in slots.entries.sortedBy { it.key }) {
            val i = old.indexOfFirst { it.slot == slot && it.sig == sig }
            if (i >= 0) after += old.removeAt(i).copy(seenAt = now) else fresh += slot to sig
        }
        val arrived = ArrayList<Sighting>()
        for ((slot, sig) in fresh) {
            // Same look, other slot of this place: it moved inside the place.
            val i = old.indexOfFirst { it.sig == sig }
            if (i >= 0) after += old.removeAt(i).copy(slot = slot, seenAt = now)
            else arrived += Sighting(place, slot, sig, now)
        }
        for (a in arrived) {
            val i = lost.indexOfLast { it.sig == a.sig } // the latest to leave
            after += if (i >= 0) a.copy(marked = lost.removeAt(i).marked) else {
                surplus += Arrival(place, a.slot, a.sig, now)
                a.copy(marked = pendingMarks.remove(a.sig))
            }
        }
        if (after.isEmpty()) places.remove(place) else places[place] = after
        for (s in old) {
            // Only an arrival somewhere else explains a departure from here.
            val i = surplus.indexOfFirst { it.sig == s.sig && it.place != place }
            if (i < 0) { lost += s; continue }
            val a = surplus.removeAt(i)
            // If this box's own arrival here was still unexplained, it is now
            // at a's place: whatever departure explains it later lands there.
            val own = surplus.indexOfFirst { it.place == place && it.slot == s.slot && it.sig == s.sig }
            if (own >= 0) surplus[own] = surplus[own].copy(place = a.place, slot = a.slot)
            if (s.marked) replace(a.place, { it.slot == a.slot && it.sig == a.sig }) { it.copy(marked = true) }
        }
    }

    /**
     * The box at [place] was seen being edited (a placed box's screen): same
     * box, new look. Not a departure + arrival, so nothing goes to "Not seen
     * lately", and its mark follows it.
     */
    fun contentChanged(place: Place, before: BoxSig, after: BoxSig, now: Long) {
        if (before == after) return
        replace(place, { it.sig == before }) { it.copy(sig = after, seenAt = now) }
    }

    /** Flips the mark of the box at [place] [slot]; its new state, null if no box seen there. */
    fun toggleAt(place: Place, slot: Int): Boolean? =
        replace(place, { it.slot == slot }) { it.copy(marked = !it.marked) }?.marked

    /** Flips the mark of this exact sighting (a list row), seen or lost. */
    fun toggle(s: Sighting): Boolean? {
        val i = lost.indexOf(s)
        if (i >= 0) { lost[i] = s.copy(marked = !s.marked); return lost[i].marked }
        return replace(s.place, { it == s }) { it.copy(marked = !it.marked) }?.marked
    }

    /** Drops this exact sighting, seen or lost: the player deleted it. */
    fun forget(s: Sighting) {
        if (lost.remove(s)) return
        val list = places[s.place]?.toMutableList() ?: return
        if (!list.remove(s)) return
        if (list.isEmpty()) places.remove(s.place) else places[s.place] = list
    }

    fun markedAt(place: Place, slot: Int, sig: BoxSig): Boolean =
        places[place]?.any { it.slot == slot && it.sig == sig && it.marked } == true

    /** Swaps the first sighting at [place] matching [which] for [edit] of it; the new one. */
    private inline fun replace(place: Place, which: (Sighting) -> Boolean, edit: (Sighting) -> Sighting): Sighting? {
        val list = places[place] ?: return null
        val i = list.indexOfFirst(which)
        if (i < 0) return null
        return edit(list[i]).also { new -> places[place] = list.toMutableList().also { it[i] = new } }
    }

    fun all(): List<Sighting> = places.values.flatten()
    fun at(place: Place): List<Sighting> = places[place].orEmpty()
    fun notSeenLately(): List<Sighting> = lost.toList()

    /** Load path: put back saved state without treating it as an observation. */
    fun restore(sightings: List<Sighting>, lostOnes: List<Sighting>) {
        places.clear(); lost.clear(); surplus.clear()
        sightings.groupBy { it.place }.forEach { (p, l) -> places[p] = l }
        lost += lostOnes
    }

    /** Pending marks onto boxes already known, one box each. */
    fun placePendingMarks() {
        for (sig in pendingMarks.toList()) {
            val target = all().firstOrNull { it.sig == sig && !it.marked } ?: lost.firstOrNull { it.sig == sig && !it.marked } ?: continue
            toggle(target)
            pendingMarks.remove(sig)
        }
    }
}

// ---- What the box list shows: places as groups, look-alikes as one row ----

/** One list row: [count] boxes that look the same, in one place. */
data class BoxRow(val sig: BoxSig, val count: Int, val first: Sighting)

/** place == null: the "Not seen lately" group. */
data class BoxGroup(val place: Place?, val rows: List<BoxRow>, val boxes: Int, val newest: Long)

/**
 * Inventory, cursor and ender chest first, then world places nearest first
 * ([distance] null = other dimension, those last, newest first), then lost.
 */
fun groupSightings(all: List<Sighting>, lost: List<Sighting>, distance: (Place) -> Double?): List<BoxGroup> {
    fun group(place: Place?, ss: List<Sighting>) = BoxGroup(
        place,
        ss.sortedBy { it.slot }.groupBy { it.sig to it.marked }.map { (k, l) -> BoxRow(k.first, l.size, l.first()) },
        ss.size,
        ss.maxOf { it.seenAt },
    )
    val fixed = listOf(Place.Inventory, Place.Cursor, Place.Ender)
    val byPlace = all.groupBy { it.place }
    val world = byPlace.filterKeys { it !in fixed }.map { (p, ss) -> group(p, ss) }
        .sortedWith(compareBy<BoxGroup>({ distance(it.place!!) ?: Double.MAX_VALUE }, { -it.newest }))
    val lostGroup = if (lost.isEmpty()) emptyList() else
        listOf(BoxGroup(null, lost.groupBy { it.sig to it.marked }.map { (k, l) -> BoxRow(k.first, l.size, l.maxBy { it.seenAt }) }, lost.size, lost.maxOf { it.seenAt }))
    return fixed.mapNotNull { p -> byPlace[p]?.let { group(p, it) } } + world + lostGroup
}

// ---- Save format (boxes.json). Plain strings so Gson needs no adapters. ----

data class SavedSighting(val place: String, val slot: Int, val sig: BoxSig, val seenAt: Long, val marked: Boolean? = null)

/** Lists are nullable: Gson fills a missing field with null, not the default. */
const val SAVE_VERSION = 2

data class SavedBoxes(
    val version: Int = SAVE_VERSION,
    val seen: List<SavedSighting>? = null,
    val lost: List<SavedSighting>? = null,
    /** Marks not yet on a box. Version-2 saves before per-box marks kept all marks here. */
    val marks: List<BoxSig>? = null,
)

/** Where 2.x last put a box, as place and slot; null when 2.x had lost it. */
fun legacyPlace(state: String, dim: String, coords: String, slot: Int): Pair<Place, Int>? {
    val c = coords.split(',').mapNotNull { it.trim().toIntOrNull() }.takeIf { it.size == 3 }
    return when {
        state == "enderchest" -> Place.Ender to slot.coerceAtLeast(0)
        state == "block" && c != null -> Place.Placed(dim, c[0], c[1], c[2]) to 0
        // 2.x "ex-inv" with a block and slot = in that chest; without = lost.
        state == "ex-inv" && c != null && slot >= 0 -> Place.Container(dim, c[0], c[1], c[2]) to slot
        else -> null
    }
}

fun encodePlace(p: Place): String = when (p) {
    Place.Inventory -> "inv"
    Place.Ender -> "ender"
    Place.Cursor -> "cursor"
    is Place.Ground -> "ground|${p.dim}|${p.x}|${p.y}|${p.z}"
    is Place.Container -> "chest|${p.dim}|${p.x}|${p.y}|${p.z}"
    is Place.Placed -> "placed|${p.dim}|${p.x}|${p.y}|${p.z}"
}

fun decodePlace(s: String): Place? {
    val f = s.split('|')
    return when (f[0]) {
        "inv" -> Place.Inventory
        "ender" -> Place.Ender
        "cursor" -> Place.Cursor
        "chest", "placed", "ground" -> {
            if (f.size != 5) return null
            val (x, y, z) = f.drop(2).map { it.toIntOrNull() ?: return null }
            when (f[0]) {
                "chest" -> Place.Container(f[1], x, y, z)
                "placed" -> Place.Placed(f[1], x, y, z)
                else -> Place.Ground(f[1], x, y, z)
            }
        }
        else -> null
    }
}

fun Sightings.snapshot(): SavedBoxes {
    fun save(l: List<Sighting>) = l.map { SavedSighting(encodePlace(it.place), it.slot, it.sig, it.seenAt, it.marked.takeIf { m -> m }) }
    return SavedBoxes(seen = save(all()), lost = save(notSeenLately()), marks = pendingMarks.toList())
}

fun Sightings.load(saved: SavedBoxes) {
    fun back(l: List<SavedSighting>?) = l.orEmpty().mapNotNull { s -> decodePlace(s.place)?.let { Sighting(it, s.slot, s.sig, s.seenAt, s.marked == true) } }
    restore(back(saved.seen), back(saved.lost))
    pendingMarks.clear()
    pendingMarks += saved.marks.orEmpty()
    placePendingMarks()
}
