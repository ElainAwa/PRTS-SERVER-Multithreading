/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftBlockEntityState.class, remap = false)
public abstract class CraftBlockEntityStateMixin implements CraftBlockEntityStateBridge {

    @Shadow
    protected abstract BlockEntity getTileEntity();

    @Shadow
    protected abstract BlockEntity getSnapshot();

    @Override
    public BlockEntity bridge$getTileEntity() {
        return this.getTileEntity();
    }

    @Override
    public BlockEntity bridge$getSnapshot() {
        return this.getSnapshot();
    }
}
