package io.izzel.arclight.common.mixin.bukkit.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.bridge.core.world.level.BlockGetterBridge;
import io.izzel.arclight.common.bridge.core.world.level.IWorldWriterBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.phys.BlockHitResult;
import org.bukkit.craftbukkit.v.util.DelegatedGeneratorAccess;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DelegatedGeneratorAccess.class)
public abstract class DelegatedGeneratorAccessMixin implements IWorldWriterBridge, BlockGetterBridge {
    @Shadow public abstract WorldGenLevel getHandle();

    @Override
    public BlockHitResult bridge$rayTraceBlock(ClipContext context, BlockPos pos) {
        return ((BlockGetterBridge) getHandle()).bridge$rayTraceBlock(context, pos);
    }

    @WrapOperation(
        method = "clip(Lnet/minecraft/world/level/ClipContext;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/BlockHitResult;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;clip(Lnet/minecraft/world/level/ClipContext;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/BlockHitResult;"),
        remap = false)
    private BlockHitResult arclight$redirectClip(WorldGenLevel instance, ClipContext context, BlockPos pos, Operation<BlockHitResult> original) {
        return ((BlockGetterBridge) instance).bridge$rayTraceBlock(context, pos);
    }

    @Override
    public boolean bridge$addEntity(Entity entity, CreatureSpawnEvent.SpawnReason reason) {
        if (getHandle() != (Object) this) {
            return ((IWorldWriterBridge) getHandle()).bridge$addEntity(entity, reason);
        } else {
            this.bridge$pushAddEntityReason(reason);
            return getHandle().addFreshEntity(entity);
        }
    }

    @Override
    public void bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason reason) {
        if (getHandle() != (Object) this) {
            ((IWorldWriterBridge) getHandle()).bridge$pushAddEntityReason(reason);
        }
    }

    @Override
    public CreatureSpawnEvent.SpawnReason bridge$getAddEntityReason() {
        if (getHandle() != (Object) this) {
            return ((IWorldWriterBridge) getHandle()).bridge$getAddEntityReason();
        }
        return null;
    }
}
