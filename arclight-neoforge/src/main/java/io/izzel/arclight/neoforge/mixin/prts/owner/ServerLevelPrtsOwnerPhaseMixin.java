/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fences retained actors at entry and preserves the NeoForge event boundaries for admitted ticks. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelPrtsOwnerPhaseMixin {

    @org.spongepowered.asm.mixin.Unique
    private static final EntityTickEvent.Pre PRTS$UNCANCELED_PRE = new EntityTickEvent.Pre(null);

    /** Behaviour: a level write must not start while a stopped batch's body may still touch that
     * level. Why here: the save event fires after the write, so only this entry precedes it.
     * Invariant: the wait is bounded and a body still running aborts the write instead of letting it
     * continue; failure: the save fails rather than reporting a write it did not fence. */
    @Inject(method = "save", at = @At("HEAD"))
    private void prts$saveFence(ProgressListener listener, boolean checkError, boolean force,
                                CallbackInfo ci) {
        if (!ServerThreadOwnerPhase.awaitInFlightOnStop(5_000L)) {
            throw new IllegalStateException(
                "owner batch bodies are still running; refusing to save the level");
        }
    }

    // Retained actors must stop before the host advances their tick or dispatches Pre.
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$skipRetainedActor(Entity entity, CallbackInfo ci) {
        if (ServerThreadOwnerPhase.skipRetainedHostEntry((ServerLevel) (Object) this, entity)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "tickNonPassenger", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/event/EventHooks;"
            + "fireEntityTickPre(Lnet/minecraft/world/entity/Entity;)"
            + "Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Pre;"))
    private EntityTickEvent.Pre prts$observePreVerdict(Entity entity, Operation<EntityTickEvent.Pre> original) {
        boolean pending = ServerThreadOwnerPhase.hasPending(entity);
        if (pending && io.izzel.arclight.neoforge.prts.kernel.PrtsEntityOwnershipEvents
            .isSoloPreListener()) {
            io.izzel.arclight.neoforge.prts.kernel.PrtsEntityOwnershipEvents.recordFastPre();
            ServerThreadOwnerPhase.observePreVerdict(entity, false);
            return PRTS$UNCANCELED_PRE;
        }
        EntityTickEvent.Pre pre = original.call(entity);
        if (pending) {
            ServerThreadOwnerPhase.observePreVerdict(entity, pre.isCanceled());
        }
        return pre;
    }

    /** Behaviour: hold the Post of a deferred row until the batch replays it in row order. Why here:
     * the wrapper would otherwise fire Post before the body ran. Invariant: every row gets exactly one
     * Post, either inline or at replay; failure: nothing extra is fired. */
    @WrapOperation(method = "tickNonPassenger", at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/event/EventHooks;"
            + "fireEntityTickPost(Lnet/minecraft/world/entity/Entity;)V"))
    private void prts$deferPost(Entity entity, Operation<Void> original) {
        if (ServerThreadOwnerPhase.isDeferred(entity)) {
            return;
        }
        original.call(entity);
    }
}