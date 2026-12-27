/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import net.minecraft.advancements.CriterionTrigger;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces SimpleCriterionTrigger's non-thread-safe IdentityHashMap with a ConcurrentHashMap and
 * defers advancement awards triggered on player workers back to the server thread so advancement
 * predicate checks run lock-free in parallel while grant events/rewards stay main-thread exact. */
@Mixin(SimpleCriterionTrigger.class)
public abstract class PrtsSimpleCriterionTriggerMixin<T extends SimpleCriterionTrigger.SimpleInstance> {

    @Shadow
    @Final
    @Mutable
    private Map<PlayerAdvancements, Set<CriterionTrigger.Listener<T>>> players;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentPlayersMap(CallbackInfo ci) {
        this.players = new ConcurrentHashMap<>();
    }

    @Inject(method = "addPlayerListener", at = @At("HEAD"), cancellable = true)
    private void prts$addConcurrentListener(PlayerAdvancements advancements,
                                            CriterionTrigger.Listener<T> listener,
                                            CallbackInfo ci) {
        this.players.compute(advancements, (ignored, set) -> {
            Set<CriterionTrigger.Listener<T>> target = set != null ? set : ConcurrentHashMap.newKeySet();
            target.add(listener);
            return target;
        });
        ci.cancel();
    }

    @Inject(method = "removePlayerListener", at = @At("HEAD"), cancellable = true)
    private void prts$removeConcurrentListener(PlayerAdvancements advancements,
                                               CriterionTrigger.Listener<T> listener,
                                               CallbackInfo ci) {
        this.players.computeIfPresent(advancements, (ignored, set) -> {
            set.remove(listener);
            return set.isEmpty() ? null : set;
        });
        ci.cancel();
    }

    @Inject(method = "removePlayerListeners", at = @At("HEAD"), cancellable = true)
    private void prts$removeAllConcurrentListeners(PlayerAdvancements advancements, CallbackInfo ci) {
        this.players.remove(advancements);
        ci.cancel();
    }

    @WrapOperation(method = "trigger", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/advancements/CriterionTrigger$Listener;run(Lnet/minecraft/server/PlayerAdvancements;)V"))
    private void prts$deferWorkerAdvancementGrant(CriterionTrigger.Listener<T> listener,
                                                  PlayerAdvancements advancements,
                                                  Operation<Void> original) {
        if (PlayerRegionParallelRuntime.isWorkerActive()
            && OwnerWorkerSideEffects.deferBroadcast(() -> original.call(listener, advancements))) {
            return;
        }
        original.call(listener, advancements);
    }
}
