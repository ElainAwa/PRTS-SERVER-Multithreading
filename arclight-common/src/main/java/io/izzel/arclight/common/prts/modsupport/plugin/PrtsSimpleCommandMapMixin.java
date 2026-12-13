/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Ported from the FeudalKings fork of Arclight, commit 381ee59959b966e43a6685f85e79855c73e927f9; see THIRD-PARTY.md. */
package io.izzel.arclight.common.prts.modsupport.plugin;

import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.SimpleCommandMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Removes the Bukkit reload commands when the operator asks for it; the switch defaults to keeping
 * them, and removal at default-install time stops a later registration from bringing the label back. */
@Mixin(value = SimpleCommandMap.class, remap = false)
public abstract class PrtsSimpleCommandMapMixin {

    @Shadow
    protected Map<String, Command> knownCommands;

    @Inject(method = "setDefaultCommands", at = @At("TAIL"))
    private void prts$dropReloadCommands(CallbackInfo ci) {
        if (!PrtsConfigManager.feature(PrtsConfigManager.MODSUPPORT, "disable-bukkit-reload-command", false)) {
            return;
        }
        Command command = this.knownCommands.remove("reload");
        this.knownCommands.remove("bukkit:reload");
        if (command != null) {
            command.unregister((CommandMap) (Object) this);
        }
    }

    // Skip already-namespaced minecraft:* Brigadier aliases when CraftServer populates vanilla
    // commands under the "minecraft" fallback prefix so no duplicate minecraft:minecraft:* entries appear.
    @Inject(method = "register(Ljava/lang/String;Ljava/lang/String;Lorg/bukkit/command/Command;)Z",
        at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$skipDuplicateMinecraftPrefix(
            String label, String fallbackPrefix, Command command,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if ("minecraft".equals(fallbackPrefix) && label != null && label.startsWith("minecraft:")) {
            cir.setReturnValue(false);
        }
    }
}
