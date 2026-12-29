/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

/** Guards Create: Factory Controller's static PromiseCounts cache under a leaf lock so controller
 * L1_LANE ticks and external peripheral/logistics queries never race on the per-tick map. */
@LoadIfMod(modid = "createfactorycontroller", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "io.github.nbcss.createfactorycontroller.content.promise.PromiseCounts",
    remap = false
)
public abstract class PrtsCfcPromiseCountsConcurrentMixin {

    @Unique
    private static final Object PRTS_PROMISE_COUNTS_LOCK = new Object();

    @WrapMethod(method = "owned", remap = false, require = 0)
    private static int prts$syncOwned(UUID network, String ownerKey, long gameTime,
                                      Operation<Integer> original) {
        synchronized (PRTS_PROMISE_COUNTS_LOCK) {
            return original.call(network, ownerKey, gameTime);
        }
    }

    @WrapMethod(method = "address", remap = false, require = 0)
    private static int prts$syncAddress(UUID network, String targetAddress, long gameTime,
                                        Operation<Integer> original) {
        synchronized (PRTS_PROMISE_COUNTS_LOCK) {
            return original.call(network, targetAddress, gameTime);
        }
    }

    @WrapMethod(method = "onAdded", remap = false, require = 0)
    private static void prts$syncOnAdded(UUID network, String ownerKey, String targetAddress,
                                         long gameTime, Operation<Void> original) {
        synchronized (PRTS_PROMISE_COUNTS_LOCK) {
            original.call(network, ownerKey, targetAddress, gameTime);
        }
    }
}
