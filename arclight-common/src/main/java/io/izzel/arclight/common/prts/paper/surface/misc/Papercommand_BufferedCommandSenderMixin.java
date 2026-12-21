/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.command.BufferedCommandSender.class, remap = false)
public abstract class Papercommand_BufferedCommandSenderMixin {

    public net.kyori.adventure.text.Component name() {
        return net.kyori.adventure.text.Component.text(
                ((org.bukkit.command.CommandSender) (Object) this).getName());
    }
}
