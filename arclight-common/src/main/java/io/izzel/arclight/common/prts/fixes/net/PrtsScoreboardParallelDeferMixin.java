/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** Defers non-empty Scoreboard objective mutations triggered inside parallel player ticks to the
 * server thread post-wave, while allowing empty-criteria lookups to complete lock-free inline. */
@Mixin(Scoreboard.class)
public abstract class PrtsScoreboardParallelDeferMixin {

    @Shadow
    @Final
    private Reference2ObjectMap<ObjectiveCriteria, List<Objective>> objectivesByCriteria;

    @Shadow
    public abstract void forAllObjectives(ObjectiveCriteria criteria, ScoreHolder holder,
                                          Consumer<ScoreAccess> action);

    @Inject(method = "forAllObjectives(Lnet/minecraft/world/scores/criteria/ObjectiveCriteria;Lnet/minecraft/world/scores/ScoreHolder;Ljava/util/function/Consumer;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferNonEmptyScoreboardMutation(ObjectiveCriteria criteria, ScoreHolder holder,
                                                      Consumer<ScoreAccess> action, CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isWorkerActive()) {
            return;
        }
        List<Objective> list = this.objectivesByCriteria.getOrDefault(criteria, Collections.emptyList());
        if (list.isEmpty()) {
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.deferBroadcast(() -> this.forAllObjectives(criteria, holder, action))) {
            ci.cancel();
        }
    }
}
