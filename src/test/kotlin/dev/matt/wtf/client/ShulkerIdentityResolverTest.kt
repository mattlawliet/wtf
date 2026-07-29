package dev.matt.wtf.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// The arbitration logic is the most bug-prone code in the mod and the only part
// that is pure - maps in, uuid out. Everything here runs on a plain JVM.
class ShulkerIdentityResolverTest {

    private val EMPTY_HASH = "generic-empty"

    private fun entry(
        uuid: String,
        state: String = "inv",
        name: String = "",
        hash: String = "",
        type: String = "minecraft:shulker_box",
        slotIndex: Int = -1,
        happy: Boolean = false,
        firstSeen: Long = 0
    ) = WTFClient.ShulkerState(
        uuid = uuid,
        state = state,
        name = name,
        contentHash = hash,
        type = type,
        slotIndex = slotIndex,
        happy = happy,
        firstSeen = firstSeen
    )

    private fun tracked(vararg entries: WTFClient.ShulkerState) =
        entries.associateBy { it.uuid }

    // --- ledgerEntryMatchesStack ---------------------------------------------

    @Test
    fun `ledger entry of a different box type never matches`() {
        val e = entry("a", type = "minecraft:red_shulker_box")
        assertEquals(
            false,
            ShulkerIdentityResolver.ledgerEntryMatchesStack(e, "", "minecraft:shulker_box", false)
        )
    }

    @Test
    fun `named box must agree on name in both directions`() {
        val named = entry("a", name = "Ores")
        // Stack claims a different name.
        assertEquals(false, ShulkerIdentityResolver.ledgerEntryMatchesStack(named, "Bones", "minecraft:shulker_box", true))
        assertEquals(true, ShulkerIdentityResolver.ledgerEntryMatchesStack(named, "Ores", "minecraft:shulker_box", true))
        // A now-named stack cannot inherit an unnamed entry's identity.
        val unnamed = entry("b", name = "Shulker Box")
        assertEquals(false, ShulkerIdentityResolver.ledgerEntryMatchesStack(unnamed, "Ores", "minecraft:shulker_box", true))
    }

    @Test
    fun `unnamed box matches on type alone - slot continuity is the signal`() {
        // Content hash deliberately ignored here: ender strips the uuid stamp on
        // reopen and server resync perturbs nested NBT, so the hash drifts.
        val e = entry("a", name = "Shulker Box", hash = "stale")
        assertEquals(true, ShulkerIdentityResolver.ledgerEntryMatchesStack(e, "Shulker Box", "minecraft:shulker_box", false))
    }

    // --- resolveBySlotIndex --------------------------------------------------

    @Test
    fun `slot resolution requires matching state and slot`() {
        val map = tracked(
            entry("a", state = "chest", slotIndex = 5, name = "Shulker Box"),
            entry("b", state = "chest", slotIndex = 9, name = "Shulker Box")
        )
        assertEquals("a", ShulkerIdentityResolver.resolveBySlotIndex(map, "chest", 5, "minecraft:shulker_box", "Shulker Box", false, emptySet()))
        assertNull(ShulkerIdentityResolver.resolveBySlotIndex(map, "ex-inv", 5, "minecraft:shulker_box", "Shulker Box", false, emptySet()))
        assertNull(ShulkerIdentityResolver.resolveBySlotIndex(map, "chest", 7, "minecraft:shulker_box", "Shulker Box", false, emptySet()))
    }

    @Test
    fun `slot resolution skips already-claimed uuids`() {
        val map = tracked(entry("a", state = "chest", slotIndex = 5, name = "Shulker Box"))
        assertNull(ShulkerIdentityResolver.resolveBySlotIndex(map, "chest", 5, "minecraft:shulker_box", "Shulker Box", false, setOf("a")))
    }

    @Test
    fun `negative slot never resolves`() {
        val map = tracked(entry("a", state = "chest", slotIndex = -1, name = "Shulker Box"))
        assertNull(ShulkerIdentityResolver.resolveBySlotIndex(map, "chest", -1, "minecraft:shulker_box", "Shulker Box", false, emptySet()))
    }

    // --- resolveTrackedChestStack -------------------------------------------

    private fun resolve(
        map: Map<String, WTFClient.ShulkerState>,
        hash: String,
        name: String = "Shulker Box",
        claimed: Set<String> = emptySet(),
        hint: String? = null,
        slotIndex: Int = -1
    ) = ShulkerIdentityResolver.resolveTrackedChestStack(
        map, hash, name, "minecraft:shulker_box", false, claimed,
        genericEmptyHash = EMPTY_HASH, preferHint = hint, slotIndex = slotIndex
    )

    @Test
    fun `an empty box hash matches nothing - every empty box shares it`() {
        val map = tracked(entry("a", hash = EMPTY_HASH))
        assertNull(resolve(map, EMPTY_HASH))
        assertNull(resolve(map, ""))
    }

    @Test
    fun `unique hash resolves`() {
        val map = tracked(entry("a", hash = "h1"), entry("b", hash = "h2"))
        assertEquals("b", resolve(map, "h2"))
    }

    @Test
    fun `ledger hint wins over every other tiebreak`() {
        val map = tracked(
            entry("a", hash = "h", happy = true, firstSeen = 1),
            entry("b", hash = "h", firstSeen = 999)
        )
        assertEquals("b", resolve(map, "h", hint = "b"))
    }

    @Test
    fun `slot pin beats happy and age when there is no hint`() {
        val map = tracked(
            entry("a", hash = "h", happy = true, firstSeen = 1),
            entry("b", hash = "h", slotIndex = 4, firstSeen = 999)
        )
        assertEquals("b", resolve(map, "h", slotIndex = 4))
    }

    @Test
    fun `a candidate pinned to a different slot is not this box`() {
        val map = tracked(entry("a", hash = "h", slotIndex = 20))
        assertNull(resolve(map, "h", slotIndex = 5))
    }

    @Test
    fun `happy entries win over unmarked ones`() {
        val map = tracked(
            entry("a", hash = "h", firstSeen = 1),
            entry("b", hash = "h", happy = true, firstSeen = 999)
        )
        assertEquals("b", resolve(map, "h"))
    }

    @Test
    fun `oldest firstSeen breaks a tie, and the result does not depend on map order`() {
        val old = entry("old", hash = "h", firstSeen = 100)
        val new = entry("new", hash = "h", firstSeen = 500)
        // Map iteration order is not stable across reloads; both orderings must
        // agree or identities swap between sessions.
        assertEquals("old", resolve(tracked(old, new), "h"))
        assertEquals("old", resolve(tracked(new, old), "h"))
    }

    @Test
    fun `claimed uuids are excluded`() {
        val map = tracked(entry("a", hash = "h", firstSeen = 1), entry("b", hash = "h", firstSeen = 2))
        assertEquals("b", resolve(map, "h", claimed = setOf("a")))
        assertNull(resolve(map, "h", claimed = setOf("a", "b")))
    }

    @Test
    fun `states that cannot hold a chest stack are ignored`() {
        val map = tracked(entry("a", state = "gone", hash = "h"))
        assertNull(resolve(map, "h"))
    }
}
