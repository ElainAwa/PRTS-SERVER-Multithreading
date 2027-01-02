package io.izzel.arclight.neoforge.mixin.neoforge;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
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
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Collections;
import java.util.List;

@Mixin(CommonHooks.class)
public abstract class CommonHooksMixin {

    // Guard null drop lists passed into CommonHooks.handleBlockDrops from any dropResources overload.
    @ModifyVariable(method = "handleBlockDrops", remap = false, at = @At("HEAD"), argsOnly = true)
    private static List<ItemEntity> prts$guardNullHandleBlockDrops(List<ItemEntity> drops) {
        return drops == null ? Collections.emptyList() : drops;
    }

    // Escalate off-thread item placement to the host thread and ensure Level.captureBlockSnapshots
    // is always reset in finally if an item useOn handler throws, preventing permanent world-wide
    // block placement corruption.
    @WrapMethod(method = "onPlaceItemIntoWorld", remap = false)
    private static InteractionResult arclight$guardOnPlaceItemIntoWorld(UseOnContext context,
                                                                        Operation<InteractionResult> original) {
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null && modScope.isSectionScoped()) {
            throw modScope.failClosedSectionEscape(context != null ? context.getClickedPos() : null);
        }
        if ((modScope != null || OwnerWorkerSideEffects.active()) && OwnerHostEventDispatch.active()) {
            return OwnerHostEventDispatch.callOnHost(() -> CommonHooks.onPlaceItemIntoWorld(context));
        }
        Level level = context != null ? context.getLevel() : null;
        boolean prevCapture = level != null && level.captureBlockSnapshots;
        boolean prevRestore = level != null && level.restoringBlockSnapshots;
        if (context != null) {
            ArclightCaptures.capturePlaceEventHand(context.getHand());
        }
        try {
            return original.call(context);
        } finally {
            ArclightCaptures.getPlaceEventHand(InteractionHand.MAIN_HAND);
            if (!prevCapture && level != null && level.captureBlockSnapshots) {
                level.captureBlockSnapshots = false;
                level.restoringBlockSnapshots = prevRestore;
                level.capturedBlockSnapshots.clear();
            }
        }
    }

    @Decorate(method = "onLivingDrops", remap = false, at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/event/entity/living/LivingDropsEvent;isCanceled()Z"))
    private static boolean arclight$monitorLivingDrops(LivingDropsEvent instance) throws Throwable {
        instance.setCanceled(EntityEventHandler.monitorLivingDrops(instance.getEntity(), instance.getSource(), (List<ItemEntity>) instance.getDrops(), instance.isCanceled()));
        return (boolean) DecorationOps.callsite().invoke(instance);
    }
}
