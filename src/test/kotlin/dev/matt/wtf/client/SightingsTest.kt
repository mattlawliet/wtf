package dev.matt.wtf.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SightingsTest {
    private val red = BoxSig("minecraft:red_shulker_box", "", "diamond x64")
    private val blue = BoxSig("minecraft:blue_shulker_box", "Tools", "pickaxe x1")
    private val chest = Place.Container("minecraft:overworld", 1, 64, 1)

    private fun Sightings.where(sig: BoxSig) = all().filter { it.sig == sig }.map { it.place }

    @Test fun reobservingAPlaceKillsGhosts() {
        // The enderGhosts bug: ender chest seen empty must not keep listing boxes.
        val s = Sightings()
        s.observe(Place.Ender, mapOf(0 to red, 1 to blue), 0)
        s.observe(Place.Inventory, mapOf(5 to red, 6 to blue), 10)
        s.observe(Place.Ender, emptyMap(), 20)
        assertEquals(listOf(Place.Inventory), s.where(red))
        assertEquals(listOf(Place.Inventory), s.where(blue))
        assertTrue(s.notSeenLately().isEmpty())
    }

    @Test fun moveIsNotALossInEitherOrder() {
        val s = Sightings()
        s.observe(chest, mapOf(0 to red), 0)
        s.observe(chest, emptyMap(), 10)          // left first
        s.observe(Place.Inventory, mapOf(3 to red), 15)
        assertTrue(s.notSeenLately().isEmpty())

        s.observe(Place.Ender, mapOf(0 to red), 20) // arrived first
        s.observe(Place.Inventory, emptyMap(), 25)
        assertTrue(s.notSeenLately().isEmpty())
        assertEquals(listOf(Place.Ender), s.where(red))
    }

    @Test fun unexplainedDisappearanceIsNotSeenLately() {
        val s = Sightings()
        s.observe(Place.Inventory, mapOf(0 to red), 0)
        s.observe(Place.Inventory, emptyMap(), 10)  // dropped / died / lava
        assertEquals(listOf(Place.Inventory), s.notSeenLately().map { it.place })
        s.observe(Place.Inventory, mapOf(2 to red), 99_000) // picked up much later
        assertTrue(s.notSeenLately().isEmpty())
    }

    @Test fun staleArrivalDoesNotSwallowALaterLoss() {
        val s = Sightings()
        s.observe(Place.Inventory, mapOf(0 to red), 0) // new box, nobody left
        s.observe(chest, mapOf(0 to red), 10)          // a twin seen elsewhere
        s.observe(chest, emptyMap(), 10 + Sightings.MOVE_WINDOW_MS + 1)
        assertEquals(1, s.notSeenLately().size)
    }

    @Test fun twinsCountSeparately() {
        val s = Sightings()
        s.observe(chest, mapOf(0 to red, 1 to red), 0)
        s.observe(chest, mapOf(0 to red), 10)
        assertEquals(1, s.where(red).size)
        assertEquals(1, s.notSeenLately().size)
    }

    @Test fun markFollowsContentChange() {
        val s = Sightings()
        val placed = Place.Placed("minecraft:overworld", 2, 64, 2)
        val emptier = red.copy(contents = "diamond x32")
        s.observe(placed, mapOf(0 to red), 0)
        s.toggleAt(placed, 0)
        s.contentChanged(placed, red, emptier, 10)
        assertEquals(listOf(emptier to true), s.at(placed).map { it.sig to it.marked })
        assertTrue(s.notSeenLately().isEmpty(), "an edit is not a loss")
    }

    private fun Sightings.marked() = (all() + notSeenLately()).filter { it.marked }.map { it.place to it.slot }

    @Test fun twinsKeepTheirOwnMarks() {
        val s = Sightings()
        s.observe(Place.Inventory, mapOf(0 to red, 1 to red), 0)
        s.toggleAt(Place.Inventory, 1)
        assertEquals(listOf<Pair<Place, Int>>(Place.Inventory to 1), s.marked())
        // the unmarked twin goes to the chest: the marked one stays put
        s.observe(Place.Inventory, mapOf(1 to red), 10)
        s.observe(chest, mapOf(0 to red), 10)
        assertEquals(listOf<Pair<Place, Int>>(Place.Inventory to 1), s.marked())
        // now the marked one follows, arriving before it is seen leaving
        s.observe(chest, mapOf(0 to red, 1 to red), 20)
        s.observe(Place.Inventory, emptyMap(), 20)
        assertEquals(listOf<Pair<Place, Int>>(chest to 1), s.marked())
        assertTrue(s.notSeenLately().isEmpty())
    }

    @Test fun markRidesAlongInsideAPlace() {
        val s = Sightings()
        s.observe(Place.Inventory, mapOf(0 to red, 1 to red), 0)
        s.toggleAt(Place.Inventory, 0)
        s.observe(Place.Inventory, mapOf(1 to red, 7 to red), 10) // marked one moved 0 -> 7
        assertEquals(listOf<Pair<Place, Int>>(Place.Inventory to 7), s.marked())
    }

    @Test fun markComesBackFromNotSeenLately() {
        val s = Sightings()
        s.observe(Place.Inventory, mapOf(0 to red, 1 to red), 0)
        s.toggleAt(Place.Inventory, 0)
        s.observe(Place.Inventory, mapOf(1 to red), 10) // the marked one left, nowhere seen
        assertEquals(listOf(true), s.notSeenLately().map { it.marked })
        s.observe(chest, mapOf(3 to red), 5_000)
        assertEquals(listOf<Pair<Place, Int>>(chest to 3), s.marked())
    }

    @Test fun markSurvivesABoxRollingOnBeforeItsMoveIsExplained() {
        // A broken placed box: the item shows up, rolls a block, and only then
        // is the block seen gone. The mark must end up where the item is.
        val s = Sightings()
        val placed = Place.Placed("ow", 0, 0, 0)
        val g1 = Place.Ground("ow", 0, 0, 0); val g2 = Place.Ground("ow", 1, 0, 0)
        s.observe(placed, mapOf(0 to red), 0)
        s.toggleAt(placed, 0)
        s.observe(g1, mapOf(0 to red), 10)
        s.observe(g2, mapOf(0 to red), 20)
        s.observe(g1, emptyMap(), 20)
        s.observe(placed, emptyMap(), 30)
        assertEquals(listOf<Pair<Place, Int>>(g2 to 0), s.marked())
        assertTrue(s.notSeenLately().isEmpty())
    }

    @Test fun pendingMarkLandsOnOneTwin() {
        val s = Sightings()
        s.pendingMarks += red
        s.observe(Place.Inventory, mapOf(0 to red, 1 to red), 0)
        assertEquals(1, s.marked().size)
    }
}

class GroupSightingsTest {
    private val red = BoxSig("red", "", "a")
    private val blue = BoxSig("blue", "Tools", "b")
    private val near = Place.Container("ow", 1, 0, 0)
    private val far = Place.Container("ow", 100, 0, 0)
    private val nether = Place.Container("nether", 0, 0, 0)

    @Test fun orderAndTwins() {
        val s = Sightings()
        s.observe(far, mapOf(0 to red), 0)
        s.observe(nether, mapOf(0 to red), 0)
        s.observe(near, mapOf(3 to blue, 1 to red, 2 to red), 0)
        s.observe(Place.Ender, mapOf(0 to blue), 0)
        s.observe(Place.Inventory, mapOf(0 to blue), 0)
        val g = groupSightings(s.all(), s.notSeenLately()) { p ->
            (p as Place.Container).takeIf { it.dim == "ow" }?.x?.toDouble()
        }
        assertEquals(listOf(Place.Inventory, Place.Ender, near, far, nether), g.map { it.place })
        val nearRows = g[2].rows
        assertEquals(listOf(red to 2, blue to 1), nearRows.map { it.sig to it.count })
        assertEquals(3, g[2].boxes)
    }

    @Test fun lostGroupComesLast() {
        val s = Sightings()
        s.observe(Place.Inventory, mapOf(0 to red), 0)
        s.observe(Place.Inventory, emptyMap(), 5_000)
        val g = groupSightings(s.all(), s.notSeenLately()) { null }
        assertEquals(listOf<Place?>(null), g.map { it.place })
    }
}

class SaveFormatTest {
    @Test fun placesRoundTrip() {
        for (p in listOf(Place.Inventory, Place.Ender, Place.Cursor, Place.Ground("minecraft:overworld", 1, 2, 3),
                Place.Container("minecraft:the_nether", -5, 64, 12), Place.Placed("a:b", 0, -60, 0)))
            assertEquals(p, decodePlace(encodePlace(p)))
        assertEquals(null, decodePlace("chest|x|1|2"))
        assertEquals(null, decodePlace("whatever"))
    }

    @Test fun snapshotRoundTripsThroughGson() {
        val red = BoxSig("red", "Redstone", "a")
        val blueLook = BoxSig("blue", "", "z")
        val s = Sightings()
        s.observe(Place.Container("ow", 1, 2, 3), mapOf(4 to red), 100)
        s.observe(Place.Inventory, mapOf(0 to red.copy(contents = "b")), 100)
        s.observe(Place.Inventory, emptyMap(), 200)
        s.toggleAt(Place.Container("ow", 1, 2, 3), 4)
        s.pendingMarks += blueLook
        val gson = com.google.gson.Gson()
        val back = Sightings().apply { load(gson.fromJson(gson.toJson(s.snapshot()), SavedBoxes::class.java)) }
        assertEquals(s.all(), back.all())
        assertEquals(s.notSeenLately(), back.notSeenLately())
        assertEquals(s.pendingMarks, back.pendingMarks)
        // a save from before a field existed loads as empty, not a crash
        Sightings().load(gson.fromJson("{}", SavedBoxes::class.java))
    }

    @Test
    fun legacyPlacesMapTo3() {
        assertEquals(Place.Ender to 12, legacyPlace("enderchest", "", "", 12))
        assertEquals(Place.Placed("minecraft:overworld", 6691, 51, -9172) to 0, legacyPlace("block", "minecraft:overworld", "6691,51,-9172", -1))
        assertEquals(Place.Container("minecraft:overworld", -12, -60, -7) to 13, legacyPlace("ex-inv", "minecraft:overworld", "-12,-60,-7", 13))
        assertEquals(null, legacyPlace("ex-inv", "minecraft:overworld", "", 4))
        assertEquals(null, legacyPlace("item", "minecraft:overworld", "1,2,3", -1))
    }

    @Test
    fun forgetDropsOneSightingSeenOrLost() {
        val sg = Sightings()
        val a = BoxSig("minecraft:shulker_box", "A", "x")
        sg.observe(Place.Ender, mapOf(0 to a, 1 to a), 0)
        sg.forget(sg.at(Place.Ender).first())
        assertEquals(1, sg.at(Place.Ender).size)
        sg.observe(Place.Ender, emptyMap(), 10_000)
        assertEquals(1, sg.notSeenLately().size)
        sg.forget(sg.notSeenLately().first())
        assertEquals(0, sg.notSeenLately().size)
        assertEquals(0, sg.all().size)
    }
}
