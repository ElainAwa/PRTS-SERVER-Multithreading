/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The real point-of-interest take at the vanilla acquisition site. Behaviour: when the bridge is
 * enabled, the acquisition reads the manager's take result before it writes the memory or fires
 * the notification, so a take that did not happen leaves no memory and no notification. Why here:
 * this synthetic lambda is the one place where the vanilla code drops that result and then writes
 * the caller's state unconditionally. Invariant: with the bridge off the vanilla body runs
 * untouched; with it on the winning take writes the same memory/notification as vanilla, and the
 * losing take writes neither. */
package io.izzel.arclight.common.prts.fixes.waitpoints;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Pair;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSingleWinnerWiring;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.DebugPackets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.AcquirePoi;
import net.minecraft.world.entity.ai.behavior.declarative.MemoryAccessor;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.pathfinder.Path;
import org.apache.commons.lang3.mutable.MutableLong;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

// The target is the synthetic lambda that the compiler generates for the ifPresent consumer. The
// lambda name and signature are checked by the startup validation; a future Minecraft revision that
// renames it fails there instead of silently running the old unconditional write.
@Mixin(AcquirePoi.class)
public abstract class PrtsPoiAcquireTakeMixin {

    @WrapMethod(method = "lambda$create$6")
    private static boolean prts$gatePoiScanByBehaviorBackoff(
        boolean onlyIfAdult,
        MutableLong nextScheduledStart,
        Long2ObjectMap<?> batchCache,
        Predicate<Holder<PoiType>> acquirablePoi,
        MemoryAccessor<?, ?> memory,
        Optional<Byte> onPoiAcquisitionEvent,
        ServerLevel level,
        PathfinderMob mob,
        long gameTime,
        Operation<Boolean> original) {
        if (!KernelSettings.entityOrChunkParallelFast() || level == null || mob == null
            || (onlyIfAdult && mob.isBaby())) {
            return original.call(onlyIfAdult, nextScheduledStart, batchCache, acquirablePoi,
                memory, onPoiAcquisitionEvent, level, mob, gameTime);
        }
        long scheduled = nextScheduledStart.getValue();
        if (scheduled == 0L || gameTime < scheduled) {
            return original.call(onlyIfAdult, nextScheduledStart, batchCache, acquirablePoi,
                memory, onPoiAcquisitionEvent, level, mob, gameTime);
        }
        BlockPos origin = mob.blockPosition();
        boolean passenger = mob.isPassenger();
        int behaviorId = PoiSingleWinnerWiring.behaviorIdentity(acquirablePoi, memory);
        long remaining = PoiSingleWinnerWiring.behaviorBackoffRemainingTicks(
            mob.getId(), behaviorId, gameTime, origin, passenger);
        if (remaining > 0L) {
            nextScheduledStart.setValue(gameTime + Math.min(20L, remaining));
            return false;
        }
        PoiSingleWinnerWiring.beginBehaviorAttempt(mob.getId(), behaviorId, gameTime, origin, passenger);
        try {
            return original.call(onlyIfAdult, nextScheduledStart, batchCache, acquirablePoi,
                memory, onPoiAcquisitionEvent, level, mob, gameTime);
        } finally {
            PoiSingleWinnerWiring.endBehaviorAttempt();
        }
    }

    @WrapOperation(
        method = "lambda$create$6",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/village/poi/PoiManager;findAllClosestFirstWithType(Ljava/util/function/Predicate;Ljava/util/function/Predicate;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/entity/ai/village/poi/PoiManager$Occupancy;)Ljava/util/stream/Stream;"))
    private static Stream<Pair<Holder<PoiType>, BlockPos>> prts$narrowPassengerPoiScan(
        PoiManager poiManager,
        Predicate<Holder<PoiType>> typePredicate,
        Predicate<BlockPos> posPredicate,
        BlockPos origin,
        int radius,
        PoiManager.Occupancy occupancy,
        Operation<Stream<Pair<Holder<PoiType>, BlockPos>>> original) {
        int effectiveRadius = PoiSingleWinnerWiring.isCurrentBehaviorAttemptPassenger()
            ? Math.min(radius, PoiSingleWinnerWiring.PASSENGER_POI_SCAN_RADIUS) : radius;
        return original.call(poiManager, typePredicate, posPredicate, origin, effectiveRadius, occupancy);
    }

    @WrapOperation(
        method = "lambda$create$6",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/behavior/AcquirePoi;findPathToPois(Lnet/minecraft/world/entity/Mob;Ljava/util/Set;)Lnet/minecraft/world/level/pathfinder/Path;"))
    private static Path prts$trackBehaviorPathOutcome(
        Mob mob, Set<Pair<Holder<PoiType>, BlockPos>> pois, Operation<Path> original) {
        Path path = original.call(mob, pois);
        PoiSingleWinnerWiring.recordCurrentBehaviorAttemptOutcome(path != null && path.canReach());
        return path;
    }

    @Inject(
        method = "findPathToPois(Lnet/minecraft/world/entity/Mob;Ljava/util/Set;)Lnet/minecraft/world/level/pathfinder/Path;",
        at = @At("HEAD"),
        cancellable = true)
    private static void prts$skipDistantPoiPathingForPassengers(
        Mob mob, Set<Pair<Holder<PoiType>, BlockPos>> pois, CallbackInfoReturnable<Path> cir) {
        if (!KernelSettings.entityOrChunkParallelFast()
            || mob == null || pois == null || pois.isEmpty()) {
            return;
        }
        BlockPos origin = mob.blockPosition();
        if (!PoiSingleWinnerWiring.isBehaviorAttemptActive()
                && mob.level() != null && !mob.level().isClientSide) {
            int poiSig = PoiSingleWinnerWiring.poiCandidateSignature(pois);
            if (PoiSingleWinnerWiring.shouldSkipPoiPathSearch(
                    mob.getId(), mob.level().getGameTime(), origin, poiSig)) {
                cir.setReturnValue(null);
                return;
            }
        }
        if (!mob.isPassenger()) {
            return;
        }
        Set<BlockPos> nearTargets = null;
        int maxValidRange = 1;
        boolean skippedAny = false;
        for (Pair<Holder<PoiType>, BlockPos> pair : pois) {
            int range = Math.max(1, pair.getFirst().value().validRange());
            BlockPos target = pair.getSecond();
            if (PoiSingleWinnerWiring.isNearPassengerPoi(origin, target, range)) {
                if (nearTargets == null) {
                    nearTargets = new HashSet<>(4);
                }
                nearTargets.add(target);
                if (range > maxValidRange) {
                    maxValidRange = range;
                }
            } else {
                skippedAny = true;
            }
        }
        if (!skippedAny) {
            return;
        }
        if (nearTargets == null) {
            cir.setReturnValue(null);
            return;
        }
        cir.setReturnValue(mob.getNavigation().createPath(nearTargets, maxValidRange));
    }

    @Inject(
        method = "findPathToPois(Lnet/minecraft/world/entity/Mob;Ljava/util/Set;)Lnet/minecraft/world/level/pathfinder/Path;",
        at = @At("RETURN"))
    private static void prts$recordPoiPathOutcome(
        Mob mob, Set<Pair<Holder<PoiType>, BlockPos>> pois, CallbackInfoReturnable<Path> cir) {
        if (!KernelSettings.entityOrChunkParallelFast()
            || PoiSingleWinnerWiring.isBehaviorAttemptActive()
            || mob == null || mob.isPassenger() || pois == null || pois.isEmpty()
            || mob.level() == null || mob.level().isClientSide) {
            return;
        }
        Path result = cir.getReturnValue();
        boolean reachable = result != null && result.canReach();
        int poiSig = PoiSingleWinnerWiring.poiCandidateSignature(pois);
        PoiSingleWinnerWiring.recordPoiPathOutcome(
            mob.getId(), mob.level().getGameTime(), mob.blockPosition(), poiSig, reachable);
    }

    @Inject(method = "lambda$create$4", at = @At("HEAD"), cancellable = true)
    private static void prts$takeResultDrivesTheWrite(PoiManager poiManager,
                                                     Predicate<Holder<PoiType>> typePredicate,
                                                     BlockPos record, MemoryAccessor memory,
                                                     ServerLevel level, Optional<Byte> notifyByte,
                                                     PathfinderMob mob,
                                                     it.unimi.dsi.fastutil.longs.Long2ObjectMap<?> jittered,
                                                     Holder<PoiType> type,
                                                     CallbackInfo ci) {
        if (!PoiSingleWinnerWiring.enabled()) {
            return;
        }
        Optional<BlockPos> taken = poiManager.take(typePredicate,
            (candidateType, candidatePos) -> candidatePos.equals(record), record, 1);
        if (taken.isEmpty()) {
            // The record went to another owner between the scan and the take: no memory, no
            // notification, no debug packet. The retry map is kept so the next attempt jitters.
            ci.cancel();
            return;
        }
        memory.set(GlobalPos.of(level.dimension(), record));
        notifyByte.ifPresent(event -> level.broadcastEntityEvent(mob, event));
        jittered.clear();
        DebugPackets.sendPoiTicketCountPacket(level, record);
        ci.cancel();
    }
}
