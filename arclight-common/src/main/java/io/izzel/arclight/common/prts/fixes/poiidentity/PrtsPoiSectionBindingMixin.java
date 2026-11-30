/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The real section storage loads or creates a point-of-interest section. Behaviour: after a
 * protected getOrLoad returns, and after the protected getOrCreate returns (which constructs a new
 * section directly and never passes through getOrLoad's return), the resulting section is bound to
 * that manager's actual level and incarnation, so the first manager.add on a new section is already
 * governed by the section's own world rather than the actor's. Why here: getOrLoad and getOrCreate
 * together are the actual section load/creation source the manager uses. Invariant: no section is
 * bound for a non-POI storage; with the feature off nothing changes; with it on, a closed, unbound
 * or mismatched manager is surfaced as an illegal state instead of silently leaving the section
 * unowned. */
package io.izzel.arclight.common.prts.fixes.poiidentity;

import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiManagerIdentityBridge;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSectionIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(SectionStorage.class)
public abstract class PrtsPoiSectionBindingMixin {

    @Inject(method = "getOrLoad", at = @At("RETURN"))
    private void prts$bindReturnedSection(long key, CallbackInfoReturnable<Optional<?>> cir) {
        if (!(((Object) this) instanceof PoiManager manager)) {
            return;
        }
        Optional<?> loaded = cir.getReturnValue();
        if (loaded == null || loaded.isEmpty()) {
            return;
        }
        prts$bindSection(loaded.get(), manager);
    }

    @Inject(method = "getOrCreate", at = @At("RETURN"))
    private void prts$bindCreatedSection(long key, CallbackInfoReturnable<Object> cir) {
        if (!(((Object) this) instanceof PoiManager manager)) {
            return;
        }
        Object created = cir.getReturnValue();
        if (created != null) {
            prts$bindSection(created, manager);
        }
    }

    @Unique
    private void prts$bindSection(Object section, PoiManager manager) {
        if (!(section instanceof PoiSectionIdentity identity)) {
            // The storage is a PoiManager, so a returned section must carry the identity contract;
            // with the feature on a missing transform is an explicit fault, not a silent unbound.
            if (EntityTickOwnership.poiEnabled()) {
                throw new IllegalStateException(
                    "the point-of-interest section identity is not transformed");
            }
            return;
        }
        boolean enabled = EntityTickOwnership.poiEnabled();
        PoiManagerIdentityBridge bridge = (PoiManagerIdentityBridge) (Object) manager;
        if (bridge.bridge$isClosed()) {
            if (enabled) {
                throw new IllegalStateException(
                    "the point-of-interest manager identity is closed");
            }
            return;
        }
        ServerLevel level = bridge.bridge$ownerLevel();
        if (level == null) {
            if (enabled) {
                throw new IllegalStateException(
                    "the point-of-interest manager identity is unbound");
            }
            return;
        }
        long incarnation = EntityTickOwnership.worldIncarnationOfLevel(level);
        if (incarnation <= 0L) {
            // Startup host: the kernel registers a world's incarnation only on its first tick, so a
            // section created during spawn/chunk load runs before that. It stays host-unbound; a
            // later getOrLoad/getOrCreate binds it once tracked, and an owner cannot use an unbound
            // section. No positive epoch is fabricated and no owner is silently made legacy.
            return;
        }
        ServerLevel captured = level;
        boolean bound = identity.bridge$sectionBinding().bind(
            EntityTickOwnership.worldIdOfLevel(captured), incarnation, manager,
            () -> !bridge.bridge$isClosed() && bridge.bridge$ownerLevel() == captured);
        if (!bound && enabled) {
            throw new IllegalStateException(
                "the point-of-interest section identity does not match the manager");
        }
    }
}
