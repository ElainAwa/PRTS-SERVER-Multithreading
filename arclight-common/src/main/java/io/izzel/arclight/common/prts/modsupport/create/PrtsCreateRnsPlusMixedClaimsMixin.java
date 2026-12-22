/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.create;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.Set;

/**
 * Serializes access to CreateRNSPlus's {@code MixedSpawnerClaims} static world and chunk indices
 * so parallel miner workers and block/chunk invalidation hooks cannot race on its
 * {@link java.util.IdentityHashMap} and fastutil maps. Lock order stays strictly above
 * {@code DepositClaimerInstanceHolder}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "create_rns_plus", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.creaternsplus.spawner.MixedSpawnerClaims", remap = false)
public abstract class PrtsCreateRnsPlusMixedClaimsMixin {

    @Unique
    private static final Object PRTS_MIXED_CLAIMS_LOCK = new Object();

    @WrapMethod(method = "spawners", remap = false)
    private static Set<BlockPos> prts$syncSpawners(@Coerce Object miner, Operation<Set<BlockPos>> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            return original.call(miner);
        }
    }

    @WrapMethod(method = "claimableDeposits", remap = false)
    private static Set<BlockPos> prts$syncClaimableDeposits(@Coerce Object miner, ServerLevel level,
                                                            Operation<Set<BlockPos>> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            return original.call(miner, level);
        }
    }

    @WrapMethod(method = "tick", remap = false)
    private static void prts$syncTick(@Coerce Object miner, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(miner);
        }
    }

    @WrapMethod(method = "nativeClaimChanged", remap = false)
    private static void prts$syncNativeClaimChanged(@Coerce Object miner, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(miner);
        }
    }

    @WrapMethod(method = "unload", remap = false)
    private static void prts$syncUnload(@Coerce Object miner, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(miner);
        }
    }

    @WrapMethod(method = "blockChanged", remap = false)
    private static void prts$syncBlockChanged(ServerLevel level, BlockPos pos, BlockState oldState,
                                              BlockState newState, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(level, pos, oldState, newState);
        }
    }

    @WrapMethod(method = "invalidateChunk", remap = false)
    private static void prts$syncInvalidateChunk(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(event);
        }
    }

    @WrapMethod(method = "levelUnloaded", remap = false)
    private static void prts$syncLevelUnloaded(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(event);
        }
    }

    @WrapMethod(method = "tagsUpdated", remap = false)
    private static void prts$syncTagsUpdated(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_MIXED_CLAIMS_LOCK) {
            original.call(event);
        }
    }
}
