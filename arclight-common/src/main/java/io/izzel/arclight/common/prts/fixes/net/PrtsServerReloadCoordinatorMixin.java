/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.player.PlayerCommandReloadRuntime;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/** Connects MinecraftServer.reloadResources to ReloadVersionCoordinator so successful reloads
 * publish an atomic next bundle epoch at the server safe point while failed reloads preserve the
 * previous bundle without mixing pre-reload and post-reload rules. */
@Mixin(MinecraftServer.class)
public abstract class PrtsServerReloadCoordinatorMixin {

    @Inject(method = "reloadResources(Ljava/util/Collection;)Ljava/util/concurrent/CompletableFuture;",
        at = @At("RETURN"))
    private void prts$coordinateReloadEpoch(Collection<String> selectedIds,
                                            CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        CompletableFuture<Void> future = cir.getReturnValue();
        if (future == null) {
            return;
        }
        PlayerCommandReloadRuntime.noteReloadBegin();
        future.whenComplete((ignored, error) ->
            PlayerCommandReloadRuntime.finishReloadSafePoint(error == null));
    }
}
