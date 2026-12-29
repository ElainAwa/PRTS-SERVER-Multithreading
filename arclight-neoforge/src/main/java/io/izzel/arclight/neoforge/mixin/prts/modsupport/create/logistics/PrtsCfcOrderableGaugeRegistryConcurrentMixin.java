/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.List;
import java.util.UUID;

/** Guards Create: Factory Controller's static OrderableGaugeRegistry maps under a leaf lock so
 * controller L1_LANE heartbeats and parallel packager summary augmentation never race. */
@LoadIfMod(modid = "createfactorycontroller", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "io.github.nbcss.createfactorycontroller.content.production.OrderableGaugeRegistry",
    remap = false
)
public abstract class PrtsCfcOrderableGaugeRegistryConcurrentMixin {

    @Unique
    private static final Object PRTS_GAUGE_REGISTRY_LOCK = new Object();

    @WrapMethod(method = "heartbeat", remap = false, require = 0)
    private static void prts$syncHeartbeat(ResourceKey<Level> dimension, BlockPos pos,
                                           List<?> entries, long gameTime,
                                           Operation<Void> original) {
        synchronized (PRTS_GAUGE_REGISTRY_LOCK) {
            original.call(dimension, pos, entries, gameTime);
        }
    }

    @WrapMethod(method = "remove", remap = false, require = 0)
    private static void prts$syncRemove(ResourceKey<Level> dimension, BlockPos pos,
                                        Operation<Void> original) {
        synchronized (PRTS_GAUGE_REGISTRY_LOCK) {
            original.call(dimension, pos);
        }
    }

    @WrapMethod(method = "pruneStale", remap = false, require = 0)
    private static void prts$syncPruneStale(long gameTime, Operation<Void> original) {
        synchronized (PRTS_GAUGE_REGISTRY_LOCK) {
            original.call(gameTime);
        }
    }

    @WrapMethod(method = "clear", remap = false, require = 0)
    private static void prts$syncClear(Operation<Void> original) {
        synchronized (PRTS_GAUGE_REGISTRY_LOCK) {
            original.call();
        }
    }

    @WrapMethod(method = "patternFor", remap = false, require = 0)
    private static List<?> prts$syncPatternFor(UUID network, long gameTime,
                                               Operation<List<?>> original) {
        synchronized (PRTS_GAUGE_REGISTRY_LOCK) {
            return original.call(network, gameTime);
        }
    }

    @Coerce
    @WrapMethod(method = "locate", remap = false, require = 0)
    private static Object prts$syncLocate(UUID network, UUID gaugeId, long gameTime,
                                          Operation<Object> original) {
        synchronized (PRTS_GAUGE_REGISTRY_LOCK) {
            return original.call(network, gaugeId, gameTime);
        }
    }
}
