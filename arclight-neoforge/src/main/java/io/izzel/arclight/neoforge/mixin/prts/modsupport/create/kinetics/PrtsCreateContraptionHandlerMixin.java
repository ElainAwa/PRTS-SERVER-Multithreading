/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs ContraptionHandler.loadedContraptions with ConcurrentHashMap and runs a read-only parallel
 * pre-pass for server-side contraption entity queries and OBB collision math before host apply. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.ContraptionHandler", remap = false)
public abstract class PrtsCreateContraptionHandlerMixin {

    @WrapMethod(method = "lambda$static$0(Lnet/minecraft/world/level/LevelAccessor;)Ljava/util/Map;", remap = false)
    private static Map<Object, Object> prts$useConcurrentLoadedContraptions(LevelAccessor world,
                                                                            Operation<Map<Object, Object>> original) {
        return new ConcurrentHashMap<>();
    }

    @WrapMethod(method = "tick(Lnet/minecraft/world/level/Level;)V", remap = false)
    private static void prts$parallelServerContraptionTick(Level world, Operation<Void> original) {
        if (!KernelSettings.modParallelFast() || !(world instanceof ServerLevel serverLevel)) {
            original.call(world);
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        String worldId = serverLevel.dimension().location().toString();
        String lease = "contraption-read:" + worldId;
        PrtsModConcurrency.ContraptionSweptHelper.ParallelRangeExecutor exec = pool != null
            ? (count, minChunk, range) -> pool.parallelFor(count, minChunk, (from, to) -> {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease(lease);
                try {
                    range.run(from, to);
                } finally {
                    OwnerUnitPermit.exit();
                }
            })
            : null;
        if (!PrtsModConcurrency.ContraptionSweptHelper.runParallelServerTick(
                serverLevel, PrtsCreateContraptionHandlerMixin.class.getClassLoader(), exec)) {
            original.call(world);
        }
    }
}
