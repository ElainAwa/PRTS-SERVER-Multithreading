/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit;

import io.izzel.arclight.common.bridge.bukkit.CraftSkullBridge;
import net.minecraft.world.item.component.ResolvableProfile;
import org.bukkit.craftbukkit.v.block.CraftSkull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftSkull.class, remap = false)
public abstract class CraftSkullMixin implements CraftSkullBridge {

    @Shadow
    private ResolvableProfile profile;

    @Override
    public ResolvableProfile bridge$getProfile() {
        return this.profile;
    }

    @Override
    public void bridge$setProfile(ResolvableProfile profile) {
        this.profile = profile;
    }
}
