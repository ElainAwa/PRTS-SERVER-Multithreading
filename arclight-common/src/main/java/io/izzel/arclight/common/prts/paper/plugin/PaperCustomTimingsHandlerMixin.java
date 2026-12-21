/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.plugin;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.CreateConstructor;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.ShadowConstructor;
import org.bukkit.plugin.AuthorNagException;
import org.spigotmc.CustomTimingsHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Paper's CustomTimingsHandler only accepts a name. CraftBukkit still calls the Spigot parent constructor.
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = CustomTimingsHandler.class, remap = false)
public abstract class PaperCustomTimingsHandlerMixin {

    @ShadowConstructor
    public void paper$constructor(String name) {
        throw new RuntimeException();
    }

    @CreateConstructor
    public void paper$constructor(String name, CustomTimingsHandler parent) {
        paper$constructor(name);
    }

    @Redirect(
        method = "<init>(Ljava/lang/String;)V",
        at = @At(value = "INVOKE", target = "Lorg/bukkit/plugin/AuthorNagException;printStackTrace()V")
    )
    private void paper$suppressDeprecatedTimingsNag(AuthorNagException ignored) {
        // CraftBukkit SpigotTimings constructs CustomTimingsHandler during server bootstrap.
    }
}
