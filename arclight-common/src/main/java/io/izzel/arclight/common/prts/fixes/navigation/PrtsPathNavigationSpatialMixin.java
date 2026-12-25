/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.navigation;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialNavigationIndex;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps {@link SpatialNavigationIndex} synchronized with active PathNavigation footprints
 * on path creation, updates, and stop calls. */
@Mixin(PathNavigation.class)
public abstract class PrtsPathNavigationSpatialMixin {

    @Shadow
    @Final
    protected Mob mob;

    @Shadow
    @Final
    protected Level level;

    @Shadow
    protected Path path;

    @Inject(method = "moveTo(Lnet/minecraft/world/level/pathfinder/Path;D)Z", at = @At("RETURN"))
    private void prts$subscribeActivePathBounds(Path nextPath, double speed,
                                                CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this.level instanceof SpatialNavigationIndex.Bridge bridge) {
            if (Boolean.TRUE.equals(cir.getReturnValue()) && this.path != null && !this.path.isDone()) {
                bridge.prts$navigationIndex().updatePath(this.mob, this.path);
            } else {
                bridge.prts$navigationIndex().unregister(this.mob);
            }
        }
    }

    @Inject(method = "recomputePath()V", at = @At("RETURN"))
    private void prts$resubscribeAfterRecompute(CallbackInfo ci) {
        if ((Object) this.level instanceof SpatialNavigationIndex.Bridge bridge) {
            if (this.path != null && !this.path.isDone()) {
                bridge.prts$navigationIndex().updatePath(this.mob, this.path);
            } else {
                bridge.prts$navigationIndex().unregister(this.mob);
            }
        }
    }

    @Inject(method = "stop()V", at = @At("HEAD"))
    private void prts$unsubscribeStoppedPath(CallbackInfo ci) {
        if ((Object) this.level instanceof SpatialNavigationIndex.Bridge bridge) {
            bridge.prts$navigationIndex().unregister(this.mob);
        }
    }
}
