/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import org.bukkit.plugin.messaging.StandardMessenger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

// Spigot inlines the channel name limit as 64. This mixin stays off NeoForge, where Paper reads a field instead.
@OnlyInPlatform({ArclightPlatform.VANILLA, ArclightPlatform.FORGE, ArclightPlatform.FABRIC})
@Mixin(value = StandardMessenger.class, remap = false)
public abstract class StandardMessengerChannelSizeMixin {

    @ModifyConstant(method = "validateAndCorrectChannel", constant = @Constant(intValue = 64))
    private static int arclight$modifyMaxChannelSize(int original) {
        return 256;
    }
}
