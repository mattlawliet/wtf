package dev.matt.wtf.gametest

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.server.MinecraftServer
import java.util.Properties

// Inventory indices, as the server's /item command and Inventory.getItem see
// them. The mod's keys are 1-based: hotbar index 2 is "hotbar:3".
private const val OFFHAND = 40

class WtfScenarios : FabricClientGameTest {
    override fun runTest(ctx: ClientGameTestContext) {
        val h = Harness(ctx)
        val props = Properties().apply {
            setProperty("level-type", "minecraft:flat")
            setProperty("difficulty", "peaceful")
            setProperty("gamemode", "survival")
            setProperty("spawn-protection", "0")
            setProperty("generate-structures", "false")
        }
        ctx.worldBuilder().createServer(props).use { server ->
            h.server = server
            var conn = server.connect()
            try {
                conn.clientLevel.waitForChunksRender()
                // The mod holds off for 100 ticks after a join.
                ctx.waitTicks(120)

                baseline(h)
                swapTwoMarkedBoxes(h)
                swapWithPlacedTwin(h)
                massMoveIdenticalBoxes(h)
            } finally {
                conn.close()
            }
        }
        h.finish()
    }

    // Is the harness itself honest: a box handed over by the server, marked
    // with the keybind, shows up as one marked record at the slot it is in.
    private fun baseline(h: Harness) = h.scenario("baseline: mark a box in hand") {
        h.area()
        h.put("hotbar.0", h.box("Alpha", h.uniqueFill()))
        h.ctx.waitTicks(60)
        h.markInHand(0)
        h.ctx.waitTicks(20)
        val r = h.one("Alpha")
        h.check(r.happy, "Alpha not marked: $r")
        h.check(r.state == "inv" && r.coords == "hotbar:1", "Alpha at ${r.state} ${r.coords}")
        h.check(h.stampAt(0) == r.uuid, "stamp on hotbar 1 is ${h.stampAt(0)}, record is ${r.uuid}")
    }

    // Two different marked boxes, one in each hand, F with no screen open. The
    // server swaps them and answers with stamp-less copies of both; the client
    // never predicted the move, so position memory still names the old slots.
    private fun swapTwoMarkedBoxes(h: Harness) = h.scenario("015: F swaps two marked boxes (hands both full)") {
        h.area()
        h.put("hotbar.2", h.box("Left", h.uniqueFill()))
        h.put("hotbar.3", h.box("Right", h.uniqueFill()))
        h.ctx.waitTicks(60)
        h.markInHand(2)
        h.markInHand(3)
        // Right goes to the offhand the ordinary way - F on it - and is checked
        // there before the gesture under test.
        h.pressF()
        h.ctx.waitTicks(60)
        val right0 = h.one("Right")
        h.note("after first F: Right at ${right0.coords}")
        h.check(right0.coords == "offhand", "setup: Right should be in the offhand, is at ${right0.coords}")

        h.select(2)
        h.pressF()
        h.ctx.waitTicks(80)
        val left = h.one("Left")
        val right = h.one("Right")
        h.note("after swap: Left=${left.state}/${left.coords} Right=${right.state}/${right.coords}")
        h.check(h.itemNameAt(OFFHAND) == "Left", "offhand holds ${h.itemNameAt(OFFHAND)}, expected Left")
        h.check(left.coords == "offhand", "Left record says ${left.coords}, box is in the offhand")
        h.check(right.coords == "hotbar:3", "Right record says ${right.coords}, box is in hotbar:3")
        h.check(h.stampAt(OFFHAND) == left.uuid, "offhand stamp ${h.stampAt(OFFHAND)?.take(8)} != Left ${left.uuid.take(8)}")
        h.check(h.stampAt(2) == right.uuid, "hotbar:3 stamp ${h.stampAt(2)?.take(8)} != Right ${right.uuid.take(8)}")
        h.check(left.happy && right.happy, "a mark was lost: Left=${left.happy} Right=${right.happy}")
    }

    // Ticket 015 as written: F moves a box to an empty offhand, and it is found
    // again by content alone - where an OLDER identical twin, placed as a block,
    // is the first candidate the hash match offers.
    private fun swapWithPlacedTwin(h: Harness) = h.scenario("015: F with an identical twin placed nearby") {
        val a = h.area()
        val fill = h.uniqueFill()
        h.put("hotbar.0", h.box("Twin", fill))
        h.ctx.waitTicks(60)
        h.markInHand(0)
        h.placeFromHotbar(0, a.below())
        h.ctx.waitTicks(40)
        val placed = h.one("Twin")
        h.check(placed.state == "block", "setup: first twin should be placed, is ${placed.state}")

        h.put("hotbar.1", h.box("Twin", fill))
        h.ctx.waitTicks(60)
        h.markInHand(1)
        h.ctx.waitTicks(20)
        val held = h.named("Twin").singleOrNull { it.state == "inv" }
        h.check(held != null, "setup: no inv record for the held twin: ${h.named("Twin")}")
        if (held == null) return@scenario

        h.pressF()
        h.ctx.waitTicks(80)
        val after = h.named("Twin")
        h.note("after F: " + after.joinToString { "${it.uuid.take(8)}=${it.state}/${it.coords}" })
        val placedNow = after.single { it.uuid == placed.uuid }
        val heldNow = after.single { it.uuid == held.uuid }
        h.check(placedNow.state == "block" && placedNow.coords == placed.coords,
            "the PLACED twin's record moved: ${placedNow.state}/${placedNow.coords}")
        h.check(heldNow.state == "inv" && heldNow.coords == "offhand",
            "the held twin's record is ${heldNow.state}/${heldNow.coords}, box is in the offhand")
        h.check(h.stampAt(OFFHAND) == held.uuid, "offhand stamp ${h.stampAt(OFFHAND)?.take(8)} != ${held.uuid.take(8)}")
        h.check(after.size == 2, "expected two Twin records, have ${after.size}")

        h.pressF()
        h.ctx.waitTicks(80)
        val back = h.named("Twin").single { it.uuid == held.uuid }
        h.check(back.coords == "hotbar:2", "after F back, held twin record says ${back.coords}")
    }

    // Ticket 010's open demo: three boxes nothing can tell apart, moved into a
    // chest and back out in single ticks. Three records must come back, not one
    // and two ghosts.
    private fun massMoveIdenticalBoxes(h: Harness) = h.scenario("010: three identical boxes moved in one gesture") {
        val a = h.area()
        h.cmd("setblock ${a.x} ${a.y} ${a.z} minecraft:chest")
        val fill = h.uniqueFill()
        for (i in 3..5) h.put("hotbar.$i", h.box("Trio", fill))
        h.ctx.waitTicks(60)
        for (i in 3..5) h.markInHand(i)
        h.ctx.waitTicks(20)
        val before = h.named("Trio")
        h.check(before.size == 3 && before.all { it.happy }, "setup: $before")

        h.openAt(a)
        h.quickMoveAll((3..5).map { h.menuSlotOfInventory(it) })
        h.closeScreen()
        h.ctx.waitTicks(40)
        val inChest = h.named("Trio")
        h.note("in chest: " + inChest.joinToString { "${it.uuid.take(8)}=${it.state}/${it.coords}#${it.slotIndex}" })
        h.check(inChest.size == 3, "expected 3 records after the move in, have ${inChest.size}")
        // A box in a chest is "ex-inv" at the chest's coords, slotIndex set.
        h.check(inChest.all { it.state == "ex-inv" && it.coords == "${a.x},${a.y},${a.z}" }, "not all in the chest: $inChest")
        h.check(inChest.map { it.slotIndex }.toSet() == setOf(0, 1, 2), "chest slots: ${inChest.map { it.slotIndex }}")

        h.openAt(a)
        h.quickMoveAll((0..2).map { h.menuSlotOfContainer(it) })
        h.closeScreen()
        h.ctx.waitTicks(80)
        val out = h.named("Trio")
        h.note("back out: " + out.joinToString { "${it.uuid.take(8)}=${it.state}/${it.coords}" })
        h.check(out.size == 3, "expected 3 records, have ${out.size}")
        h.check(out.all { it.happy }, "a mark was lost: $out")
        h.check(out.all { it.state == "inv" }, "not all back in the inventory: $out")
        h.check(out.map { it.coords }.toSet().size == 3, "records share a slot: $out")
        val stamps = (0..35).mapNotNull { h.stampAt(it) }.toSet()
        h.check(out.all { it.uuid in stamps }, "a record's uuid is on no stack: $out vs ${stamps.map { it.take(8) }}")
        h.check(before.map { it.uuid }.toSet() == out.map { it.uuid }.toSet(), "identities changed: before $before after $out")
    }

    @Suppress("unused")
    private fun onServer(h: Harness, f: (MinecraftServer) -> Unit) = h.server.runOnServer<RuntimeException> { f(it) }
}
