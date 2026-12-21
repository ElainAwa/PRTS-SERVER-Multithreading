/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit;

import io.izzel.arclight.common.bridge.bukkit.CraftMetaSkullBridge;
import net.minecraft.world.item.component.ResolvableProfile;
import org.bukkit.craftbukkit.v.inventory.CraftMetaSkull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftMetaSkull.class, remap = false)
public abstract class CraftMetaSkullMixin implements CraftMetaSkullBridge {

    @Shadow
    private ResolvableProfile profile;

    @Shadow
    private void setProfile(ResolvableProfile profile) {
        throw new AssertionError();
    }

    @Override
    public ResolvableProfile bridge$getProfile() {
        return this.profile;
    }

    @Override
    public void bridge$setProfile(ResolvableProfile profile) {
        this.setProfile(profile);
    }
}
