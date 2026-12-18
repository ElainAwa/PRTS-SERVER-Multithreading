/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import org.objectweb.asm.Opcodes;
import org.spigotmc.CustomTimingsHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// CraftBukkit still reads JavaPluginLoader.pluginParentTimer. Paper's loader class does not declare that field.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = org.bukkit.craftbukkit.v.SpigotTimings.class, remap = false)
public abstract class PaperSpigotTimingsMixin {

    @Unique
    private static final CustomTimingsHandler paper$pluginParentTimer = new CustomTimingsHandler("** Plugins");

    @Redirect(
        method = "<clinit>",
        at = @At(
            value = "FIELD",
            target = "Lorg/bukkit/plugin/java/JavaPluginLoader;pluginParentTimer:Lorg/spigotmc/CustomTimingsHandler;",
            opcode = Opcodes.GETSTATIC
        )
    )
    private static CustomTimingsHandler paper$pluginParentTimer() {
        return paper$pluginParentTimer;
    }
}
