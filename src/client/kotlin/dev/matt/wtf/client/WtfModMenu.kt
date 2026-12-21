package dev.matt.wtf.client

import com.terraformersmc.modmenu.api.ConfigScreenFactory
import com.terraformersmc.modmenu.api.ModMenuApi
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** Mod Menu's config button. Only loaded when Mod Menu is installed. */
class WtfModMenu : ModMenuApi {
    override fun getModConfigScreenFactory() = ConfigScreenFactory<Screen> { parent -> WtfConfigScreen(parent) }
}

class WtfConfigScreen(private val parent: Screen) : Screen(Component.literal("WTF")) {
    override fun init() {
        val x = width / 2 - 100
        addRenderableWidget(
            CycleButton.booleanBuilder(Component.literal("All seen"), Component.literal("Marked only"), WTFClient.getShowAllBoxes())
                .create(x, height / 2 - 24, 200, 20, Component.literal("Box list")) { _, v -> WTFClient.setShowAllBoxes(v) }
        )
        addRenderableWidget(Button.builder(Component.literal("Done")) { onClose() }.bounds(x, height / 2 + 4, 200, 20).build())
    }

    override fun onClose() { minecraft.setScreenAndShow(parent) }
}
