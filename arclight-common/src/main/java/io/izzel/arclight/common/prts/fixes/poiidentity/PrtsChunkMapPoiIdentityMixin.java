/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Binds the real point-of-interest manager to the real level that constructs it. Behaviour: after
 * the chunk map constructor has assigned its manager, the manager's identity is bound to this chunk
 * map's level; at the head of the real close the identity is closed before the manager is released.
 * Why here: this constructor is the actual manager creation site and this close is the actual
 * manager owner teardown, so no wrapper or substituted world is needed. Invariant: the constructor
 * and close bodies, their order and their exceptions are unchanged. If close then throws, the
 * identity stays closed while the manager may still be live: a conservative denial of later binds,
 * not a claim that teardown completed; no identity consumer is connected yet. */
package io.izzel.arclight.common.prts.fixes.poiidentity;

import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiManagerIdentityBridge;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
public abstract class PrtsChunkMapPoiIdentityMixin {

    @Shadow @Final private PoiManager poiManager;
    @Shadow @Final public ServerLevel level;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$bindPoiIdentity(CallbackInfo ci) {
        ((PoiManagerIdentityBridge) (Object) this.poiManager)
            .bridge$bindActual(this.level, null);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void prts$invalidatePoiIdentity(CallbackInfo ci) {
        ((PoiManagerIdentityBridge) (Object) this.poiManager).bridge$invalidate();
    }
}
