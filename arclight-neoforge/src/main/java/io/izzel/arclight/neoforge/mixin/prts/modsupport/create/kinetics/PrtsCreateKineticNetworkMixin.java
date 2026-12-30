/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs Create's KineticNetwork maps with ConcurrentHashMap, guards network topology/stress
 * mutations with per-network locks, and prevents cold-chunk worker lookups from evicting live
 * generators or members during capacity/stress recalculation. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.KineticNetwork", remap = false)
public abstract class PrtsCreateKineticNetworkMixin {

    @Shadow(remap = false)
    public Map<Object, Float> sources;

    @Shadow(remap = false)
    public Map<Object, Float> members;

    @Shadow(remap = false)
    public abstract void updateNetwork();

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentKineticMaps(CallbackInfo ci) {
        this.sources = new ConcurrentHashMap<>();
        this.members = new ConcurrentHashMap<>();
    }

    @WrapOperation(
        method = {"calculateCapacity()F", "calculateStress()F"},
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
        remap = false)
    private BlockEntity prts$protectColdChunkKineticMember(Level level, BlockPos pos,
                                                           Operation<BlockEntity> original) {
        BlockEntity resolved = original.call(level, pos);
        if (resolved != null || !ModWaveScope.active() || !(level instanceof ServerLevel sl) || pos == null) {
            return resolved;
        }
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        if (io.izzel.arclight.common.prts.support.PrtsSableBridge.isInSubLevelBounds(sl, cx, cz)) {
            net.minecraft.world.level.chunk.LevelChunk plotChunk =
                io.izzel.arclight.common.prts.support.PrtsSableBridge.getPlotChunkNow(sl, cx, cz);
            if (plotChunk != null) {
                BlockEntity plotBe = plotChunk.getBlockEntity(pos);
                if (plotBe != null) {
                    return plotBe;
                }
            }
        }
        if (sl.getChunkSource().getChunkNow(cx, cz) == null) {
            BlockEntity tracked = prts$findLiveTrackedMemberAt(pos);
            if (tracked != null) {
                ModWaveScope.deferWorldSyncOnActiveWorkerScope(this::updateNetwork);
                return tracked;
            }
        }
        return null;
    }

    @Unique
    private BlockEntity prts$findLiveTrackedMemberAt(BlockPos pos) {
        int px = pos.getX();
        int py = pos.getY();
        int pz = pos.getZ();
        for (Object key : this.sources.keySet()) {
            if (key instanceof BlockEntity be && !be.isRemoved()) {
                BlockPos bp = be.getBlockPos();
                if (bp.getX() == px && bp.getY() == py && bp.getZ() == pz) {
                    return be;
                }
            }
        }
        for (Object key : this.members.keySet()) {
            if (key instanceof BlockEntity be && !be.isRemoved()) {
                BlockPos bp = be.getBlockPos();
                if (bp.getX() == px && bp.getY() == py && bp.getZ() == pz) {
                    return be;
                }
            }
        }
        return null;
    }

    @WrapMethod(method = "initFromTE(FFI)V", remap = false)
    private synchronized void prts$syncInitFromTE(float maxStress, float currentStress, int members,
                                                  Operation<Void> original) {
        original.call(maxStress, currentStress, members);
    }

    @WrapMethod(method = "addSilently(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;FF)V", remap = false)
    private synchronized void prts$syncAddSilently(@Coerce Object be, float lastCapacity, float lastStress,
                                                   Operation<Void> original) {
        original.call(be, lastCapacity, lastStress);
    }

    @WrapMethod(method = "add(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)V", remap = false)
    private synchronized void prts$syncAdd(@Coerce Object be, Operation<Void> original) {
        original.call(be);
    }

    @WrapMethod(method = "remove(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)V", remap = false)
    private synchronized void prts$syncRemove(@Coerce Object be, Operation<Void> original) {
        original.call(be);
    }

    @WrapMethod(method = "updateCapacityFor(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;F)V", remap = false)
    private synchronized void prts$syncUpdateCapacityFor(@Coerce Object be, float capacity,
                                                         Operation<Void> original) {
        original.call(be, capacity);
    }

    @WrapMethod(method = "updateStressFor(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;F)V", remap = false)
    private synchronized void prts$syncUpdateStressFor(@Coerce Object be, float stress,
                                                       Operation<Void> original) {
        original.call(be, stress);
    }

    @WrapMethod(method = "sync()V", remap = false)
    private synchronized void prts$syncNetwork(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "updateCapacity()V", remap = false)
    private synchronized void prts$syncUpdateCapacity(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "updateStress()V", remap = false)
    private synchronized void prts$syncUpdateStress(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "updateNetwork()V", remap = false)
    private synchronized void prts$syncUpdateNetwork(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "calculateCapacity()F", remap = false)
    private synchronized float prts$syncCalculateCapacity(Operation<Float> original) {
        return original.call();
    }

    @WrapMethod(method = "calculateStress()F", remap = false)
    private synchronized float prts$syncCalculateStress(Operation<Float> original) {
        return original.call();
    }
}
