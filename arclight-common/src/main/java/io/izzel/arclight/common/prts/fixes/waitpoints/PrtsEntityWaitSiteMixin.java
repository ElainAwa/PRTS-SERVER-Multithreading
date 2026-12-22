/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Times the entity position write every move funnels through and admits it first under an owner body. */
package io.izzel.arclight.common.prts.fixes.waitpoints;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyLease;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import io.izzel.arclight.common.prts.support.PrtsWaitSites;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(Entity.class)
public abstract class PrtsEntityWaitSiteMixin {

    @Shadow
    private EntityInLevelCallback levelCallback;

    /**
     * Wraps the real position write: the wait site times it as before, and a write inside an opt-in
     * owner body first borrows the body's actor credential and admits the membership and directory
     * rights. Entities not yet added to a level (null levelCallback, e.g. newly constructed drops,
     * babies, or golems) only write private coordinates and bypass level-directory admission. A
     * refused admission performs no position write.
     */
    @WrapMethod(method = "setPosRaw(DDD)V")
    private void prts$admitSetPosRaw(double x, double y, double z, Operation<Void> original) {
        if (this.levelCallback == null || this.levelCallback == EntityInLevelCallback.NULL) {
            original.call(x, y, z);
            return;
        }
        Entity self = (Entity) (Object) this;
        if (ModWaveScope.active()
                || TickParallelRuntime.active()
                || BlockEntityParallelRuntime.active()) {
            if (!OwnerHostEventDispatch.active()) {
                original.call(x, y, z);
                return;
            }
            BlockPos cur = self.blockPosition();
            if (!(self instanceof net.minecraft.server.level.ServerPlayer)
                && (net.minecraft.util.Mth.floor(x) >> 4) == (cur.getX() >> 4)
                && (net.minecraft.util.Mth.floor(y) >> 4) == (cur.getY() >> 4)
                && (net.minecraft.util.Mth.floor(z) >> 4) == (cur.getZ() >> 4)) {
                original.call(x, y, z);
                return;
            }
            OwnerHostEventDispatch.callOnHost(() -> {
                original.call(x, y, z);
                return null;
            });
            return;
        }
        PrtsWaitSites.begin(PrtsWaitSites.ENTITY_SET_POS_RAW);
        try {
            if (!OwnerBodyLease.admitNativeSetPos(self, x, y, z, () -> original.call(x, y, z))) {
                throw new IllegalStateException("native position resources were refused before the write");
            }
        } finally {
            PrtsWaitSites.end(PrtsWaitSites.ENTITY_SET_POS_RAW, self.level());
        }
    }

    @Inject(method = "adjustSpawnLocation", at = @At("HEAD"))
    private void prts$openAdjustSpawnLocation(ServerLevel level, BlockPos pos,
                                              CallbackInfoReturnable<BlockPos> cir) {
        PrtsWaitSites.begin(PrtsWaitSites.ENTITY_ADJUST_SPAWN_LOCATION);
    }

    @Inject(method = "adjustSpawnLocation", at = @At("RETURN"))
    private void prts$closeAdjustSpawnLocation(ServerLevel level, BlockPos pos,
                                               CallbackInfoReturnable<BlockPos> cir) {
        PrtsWaitSites.end(PrtsWaitSites.ENTITY_ADJUST_SPAWN_LOCATION, level);
    }
}
