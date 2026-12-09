/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Behaviour: native take/release uses the actual manager identity and exact candidate.
 * Why: take's lambda discards acquireTicket's boolean, so confirmed capacity refusal must return empty.
 * Why here: wrapping the manager and candidate calls preserves their native scan and callback order.
 * Invariant: unknown ownership or a closed manager faults; disabled, original bodies remain unchanged. */
package io.izzel.arclight.common.prts.fixes.waitpoints;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiManagerIdentityBridge;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSingleWinnerWiring;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

@Mixin(PoiManager.class)
public abstract class PrtsPoiManagerSingleWinnerMixin {

    /** Carries the actual manager across the native scan and preserves its candidate's acquire result. */
    @WrapMethod(method = "take")
    private Optional<BlockPos> prts$takeKeepsTheRealAcquireResult(
        Predicate<Holder<PoiType>> type,
        BiPredicate<Holder<PoiType>, BlockPos> position,
        BlockPos pos, int radius,
        Operation<Optional<BlockPos>> original) {
        if (!PoiSingleWinnerWiring.capacityBridgeEnabled()) {
            return original.call(type, position, pos, radius);
        }
        long handle = PoiSingleWinnerWiring.beginTake();
        long manager = 0L;
        Optional<BlockPos> result;
        try {
            ServerLevel captured = prts$actualLevel();
            manager = PoiSingleWinnerWiring.beginManagerTake(this, captured,
                () -> !prts$identityClosed() && prts$actualLevel() == captured);
            result = PoiSingleWinnerWiring.finishTake(handle,
                original.call(type, position, pos, radius));
        } finally {
            PoiSingleWinnerWiring.endManagerCall(manager);
            PoiSingleWinnerWiring.endTake(handle);
        }
        int maxTickets = result == null || result.isEmpty() ? 0
            : ((PoiManager) (Object) this).getType(result.get())
                .map(poiType -> poiType.value().maxTickets()).orElse(0);
        PoiSingleWinnerWiring.noteTakeResult(pos, result, maxTickets);
        return result;
    }

    /** Binds the exact record the manager's own take candidate call is about to mutate, so a raw
     * nested acquire of another record can neither borrow the world nor poison the take result. */
    @WrapOperation(method = "method_19128",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/village/poi/PoiRecord;acquireTicket()Z"))
    private static boolean prts$bindTakeCandidate(PoiRecord record, Operation<Boolean> original) {
        PoiSingleWinnerWiring.Binding binding = PoiSingleWinnerWiring.bindTakeCandidate(record);
        try {
            return original.call(record);
        } finally {
            PoiSingleWinnerWiring.restoreCandidate(binding);
        }
    }

    /** Checks the tracked holder before release and binds the actual manager while resolving its record. */
    @WrapMethod(method = "release")
    private boolean prts$releaseUnderManagerContext(BlockPos pos, Operation<Boolean> original) {
        if (!PoiSingleWinnerWiring.capacityBridgeEnabled()) {
            return original.call(pos);
        }
        if (PoiSingleWinnerWiring.refuseForeignRelease(pos)) {
            return false;
        }
        long manager = 0L;
        boolean released;
        try {
            ServerLevel captured = prts$actualLevel();
            manager = PoiSingleWinnerWiring.beginManagerRelease(this, captured, pos.asLong(),
                () -> !prts$identityClosed() && prts$actualLevel() == captured);
            released = original.call(pos);
        } finally {
            PoiSingleWinnerWiring.endManagerCall(manager);
        }
        PoiSingleWinnerWiring.noteReleaseResult(pos, released);
        return released;
    }

    @Unique
    private ServerLevel prts$actualLevel() {
        return ((PoiManagerIdentityBridge) (Object) this).bridge$ownerLevel();
    }

    @Unique
    private boolean prts$identityClosed() {
        return ((PoiManagerIdentityBridge) (Object) this).bridge$isClosed();
    }
}
