/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import org.bukkit.command.CommandSender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(value = co.aikar.timings.TimingsReportListener.class, remap = false)
public abstract class Paperco_aikar_timings_TimingsReportListenerMixin {

    @Shadow
    @Final
    private List<CommandSender> senders;

    public net.kyori.adventure.text.Component name() {
        CommandSender sender = this.senders.get(0);
        if (sender instanceof co.aikar.timings.TimingsReportListener) {
            return net.kyori.adventure.text.Component.text("Timings");
        }
        return sender.name();
    }
}
