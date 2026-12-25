/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Serializes Lootr DataStorage decay and refresh table accesses so Lootr block entities can run
 * spatially in parallel without racing on DimensionDataStorage or NewTickingData fastutil maps. */
@LoadIfMod(modid = "lootr", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "noobanidus.mods.lootr.common.data.DataStorage", remap = false)
public abstract class PrtsLootrDataStorageGuardMixin {

    @Unique
    private static final Object PRTS_TICK_DATA_LOCK = new Object();

    @WrapMethod(method = "getDecayValue(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;)I",
        remap = false)
    private static int prts$syncGetDecayValue(@Coerce Object provider, Operation<Integer> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            return original.call(provider);
        }
    }

    @WrapMethod(method = "setDecaying(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;)V",
        remap = false)
    private static void prts$syncSetDecaying(@Coerce Object provider, Operation<Void> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            original.call(provider);
        }
    }

    @WrapMethod(method = "removeDecayed(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;)V",
        remap = false)
    private static void prts$syncRemoveDecayed(@Coerce Object provider, Operation<Void> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            original.call(provider);
        }
    }

    @WrapMethod(method = "getRefreshValue(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;)I",
        remap = false)
    private static int prts$syncGetRefreshValue(@Coerce Object provider, Operation<Integer> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            return original.call(provider);
        }
    }

    @WrapMethod(method = "setRefreshing(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;)V",
        remap = false)
    private static void prts$syncSetRefreshing(@Coerce Object provider, Operation<Void> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            original.call(provider);
        }
    }

    @WrapMethod(method = "removeRefreshed(Lnoobanidus/mods/lootr/common/api/data/ILootrInfoProvider;)V",
        remap = false)
    private static void prts$syncRemoveRefreshed(@Coerce Object provider, Operation<Void> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            original.call(provider);
        }
    }

    @WrapMethod(method = "doTick()V", remap = false)
    private static void prts$syncDoTick(Operation<Void> original) {
        synchronized (PRTS_TICK_DATA_LOCK) {
            original.call();
        }
    }
}
