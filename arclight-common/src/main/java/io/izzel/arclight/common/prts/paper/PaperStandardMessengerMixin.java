/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import org.bukkit.plugin.messaging.StandardMessenger;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Paper reads Messenger.MAX_CHANNEL_SIZE instead of the Spigot constant 64.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = StandardMessenger.class, remap = false)
public abstract class PaperStandardMessengerMixin {

    @Redirect(
            method = "validateAndCorrectChannel",
            at = @At(
                    value = "FIELD",
                    target = "Lorg/bukkit/plugin/messaging/Messenger;MAX_CHANNEL_SIZE:I",
                    opcode = Opcodes.GETSTATIC
            )
    )
    private static int paper$maxChannelSize() {
        return 256;
    }
}
