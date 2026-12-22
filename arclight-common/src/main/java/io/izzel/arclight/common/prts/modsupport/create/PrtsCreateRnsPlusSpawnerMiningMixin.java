/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.create;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Serializes CreateRNSPlus's {@code SpawnerMining} server map, per-level target tables, and clock
 * schedule so parallel miner workers and spawner ticks can update and query suppression without
 * racing on its {@link java.util.IdentityHashMap} and {@link java.util.TreeSet}. Lock order stays
 * strictly above {@code MixedSpawnerClaims}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "create_rns_plus", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.creaternsplus.spawner.SpawnerMining", remap = false)
public abstract class PrtsCreateRnsPlusSpawnerMiningMixin {

    @Unique
    private static final Object PRTS_SPAWNER_MINING_LOCK = new Object();

    @WrapMethod(method = "update", remap = false)
    private static void prts$syncUpdate(@Coerce Object miner, Operation<Void> original) {
        synchronized (PRTS_SPAWNER_MINING_LOCK) {
            original.call(miner);
        }
    }

    @WrapMethod(method = "unload", remap = false)
    private static void prts$syncUnload(@Coerce Object miner, Operation<Void> original) {
        synchronized (PRTS_SPAWNER_MINING_LOCK) {
            original.call(miner);
        }
    }

    @WrapMethod(method = "suppresses", remap = false)
    private static boolean prts$syncSuppresses(ServerLevel level, BlockPos pos, SpawnerBlockEntity spawner,
                                               Operation<Boolean> original) {
        synchronized (PRTS_SPAWNER_MINING_LOCK) {
            return original.call(level, pos, spawner);
        }
    }

    @WrapMethod(method = "onServerTick", remap = false)
    private static void prts$syncOnServerTick(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_SPAWNER_MINING_LOCK) {
            original.call(event);
        }
    }

    @WrapMethod(method = "onLevelUnload", remap = false)
    private static void prts$syncOnLevelUnload(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_SPAWNER_MINING_LOCK) {
            original.call(event);
        }
    }

    @WrapMethod(method = "onServerStopped", remap = false)
    private static void prts$syncOnServerStopped(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_SPAWNER_MINING_LOCK) {
            original.call(event);
        }
    }
}
