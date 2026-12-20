/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import net.minecraft.network.chat.Component;
import org.bukkit.craftbukkit.v.entity.CraftTextDisplay;

public final class PaperTextDisplays {

    private PaperTextDisplays() {
    }

    public static net.kyori.adventure.text.Component text(CraftTextDisplay display) {
        return PaperAdventure.toAdventure(display.getHandle().getText());
    }

    public static void text(CraftTextDisplay display, net.kyori.adventure.text.Component text) {
        display.getHandle().setText(text == null ? Component.empty() : PaperAdventure.toVanilla(text));
    }
}
