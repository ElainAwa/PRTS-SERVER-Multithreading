package io.izzel.arclight.neoforge.mixin.neoforge;

import io.izzel.arclight.common.mod.server.event.EntityEventHandler;
import io.izzel.arclight.common.mod.util.ArclightCaptures;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.List;

@Mixin(CommonHooks.class)
public abstract class CommonHooksMixin {

    // Guard null drop lists passed into CommonHooks.handleBlockDrops from any dropResources overload.
    @ModifyVariable(method = "handleBlockDrops", remap = false, at = @At("HEAD"), argsOnly = true)
    private static List<ItemEntity> prts$guardNullHandleBlockDrops(List<ItemEntity> drops) {
        return drops == null ? Collections.emptyList() : drops;
    }

    // Escalate off-thread item placement to the host thread because NeoForge toggles Level.captureBlockSnapshots
    // and mutates the unsynchronized Level.capturedBlockSnapshots list around BlockEvent.EntityPlaceEvent.
    @Inject(method = "onPlaceItemIntoWorld", remap = false, at = @At("HEAD"), cancellable = true)
    private static void arclight$captureHand(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if ((ModWaveScope.active() || OwnerWorkerSideEffects.active()) && OwnerHostEventDispatch.active()) {
            cir.setReturnValue(OwnerHostEventDispatch.callOnHost(() -> CommonHooks.onPlaceItemIntoWorld(context)));
            return;
        }
        ArclightCaptures.capturePlaceEventHand(context.getHand());
    }

    @Inject(method = "onPlaceItemIntoWorld", remap = false, at = @At("RETURN"))
    private static void arclight$removeHand(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ArclightCaptures.getPlaceEventHand(InteractionHand.MAIN_HAND);
    }

    @Decorate(method = "onLivingDrops", remap = false, at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/event/entity/living/LivingDropsEvent;isCanceled()Z"))
    private static boolean arclight$monitorLivingDrops(LivingDropsEvent instance) throws Throwable {
        instance.setCanceled(EntityEventHandler.monitorLivingDrops(instance.getEntity(), instance.getSource(), (List<ItemEntity>) instance.getDrops(), instance.isCanceled()));
        return (boolean) DecorationOps.callsite().invoke(instance);
    }
}
