/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Isolates WheelMountBlockEntity.queuedWheelMounts by ServerLevel while preserving Set deduplication
 * so flushing batched wheel forces in one dimension never applies or drops other dimensions' mounts.
 */
@LoadIfMod(modid = "offroad", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity", remap = false)
public abstract class PrtsOffroadWheelMountIsolationMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Collection<Object> queuedWheelMounts;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$syncQueuedWheelMounts(CallbackInfo ci) {
        Set<Object> synced = Collections.synchronizedSet(new ObjectOpenHashSet<>());
        if (queuedWheelMounts != null) {
            synced.addAll(queuedWheelMounts);
        }
        queuedWheelMounts = synced;
    }

    @WrapMethod(method = "applyAllBatchedForces(Lnet/minecraft/server/level/ServerLevel;D)V", remap = false)
    private static void prts$isolateBatchedForcesByLevel(ServerLevel level, double delta, Operation<Void> original) {
        synchronized (queuedWheelMounts) {
            if (queuedWheelMounts.isEmpty()) {
                return;
            }
            List<Object> forLevel = new ArrayList<>();
            List<Object> forOtherLevels = new ArrayList<>();
            for (Object entry : queuedWheelMounts) {
                if (entry instanceof BlockEntity be) {
                    if (be.isRemoved()) {
                        continue;
                    }
                    if (be.getLevel() == level) {
                        forLevel.add(entry);
                    } else if (be.getLevel() != null) {
                        forOtherLevels.add(entry);
                    }
                }
            }
            queuedWheelMounts.clear();
            if (!forLevel.isEmpty()) {
                queuedWheelMounts.addAll(forLevel);
                try {
                    original.call(level, delta);
                } finally {
                    queuedWheelMounts.clear();
                    if (!forOtherLevels.isEmpty()) {
                        queuedWheelMounts.addAll(forOtherLevels);
                    }
                }
            } else if (!forOtherLevels.isEmpty()) {
                queuedWheelMounts.addAll(forOtherLevels);
            }
        }
    }
}
