package io.izzel.arclight.common.mixin.bukkit;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockStateBridge;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.v.block.CraftBlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CraftBlockState.class)
public abstract class CraftBlockStateMixin implements CraftBlockStateBridge {

    @Shadow(remap = false) protected BlockState data;

    @Shadow(remap = false)
    protected abstract void requirePlaced();

    @Shadow(remap = false)
    protected abstract void ensureNoWorldGeneration();

    @Override
    public void bridge$requirePlaced() {
        this.requirePlaced();
    }

    @Override
    public void bridge$ensureNoWorldGeneration() {
        this.ensureNoWorldGeneration();
    }

    @Override
    public String toString() {
        return this.data.toString();
    }
}
