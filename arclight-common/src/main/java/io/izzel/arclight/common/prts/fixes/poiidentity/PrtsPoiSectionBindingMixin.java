/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Binds loaded or created POI sections once on the column-load and creation slow paths instead of
 * intercepting every cached getOrLoad hit. Invariant: non-POI storages are untouched; already-bound
 * sections short-circuit lock-free; closed or mismatched managers fail fast when POI ownership is on. */
package io.izzel.arclight.common.prts.fixes.poiidentity;

import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiManagerIdentityBridge;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSectionBinding;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSectionIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(SectionStorage.class)
public abstract class PrtsPoiSectionBindingMixin {

    @Shadow
    @Final
    private Long2ObjectMap<Optional<?>> storage;

    @Shadow
    @Final
    protected LevelHeightAccessor levelHeightAccessor;

    @Inject(method = "readColumn(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/resources/RegistryOps;Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At("RETURN"))
    private void prts$bindLoadedColumnSections(ChunkPos pos, RegistryOps<?> ops, CompoundTag tag,
                                               CallbackInfo ci) {
        if (tag == null || !(((Object) this) instanceof PoiManager manager)) {
            return;
        }
        int minY = this.levelHeightAccessor.getMinSection();
        int maxY = this.levelHeightAccessor.getMaxSection();
        for (int y = minY; y < maxY; y++) {
            Optional<?> loaded = this.storage.get(SectionPos.asLong(pos.x, y, pos.z));
            if (loaded != null && loaded.isPresent()) {
                prts$bindSection(loaded.get(), manager);
            }
        }
    }

    @Inject(method = "getOrLoad", at = @At("RETURN"))
    private void prts$lazyBindOnGetOrLoad(long key, CallbackInfoReturnable<Optional<?>> cir) {
        if (!(((Object) this) instanceof PoiManager manager)) {
            return;
        }
        Optional<?> result = cir.getReturnValue();
        if (result == null || result.isEmpty()) {
            return;
        }
        Object section = result.get();
        if (section instanceof PoiSectionIdentity identity
            && identity.bridge$sectionBinding().snapshot().bound()) {
            return;
        }
        prts$bindSection(section, manager);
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
            if (EntityTickOwnership.poiEnabled()) {
                throw new IllegalStateException(
                    "the point-of-interest section identity is not transformed");
            }
            return;
        }
        PoiManagerIdentityBridge bridge = (PoiManagerIdentityBridge) (Object) manager;
        ServerLevel level = bridge.bridge$ownerLevel();
        PoiSectionBinding binding = identity.bridge$sectionBinding();
        if (level != null && binding.isBoundToLive(manager, level)) {
            return;
        }
        boolean enabled = EntityTickOwnership.poiEnabled();
        if (bridge.bridge$isClosed()) {
            if (enabled) {
                throw new IllegalStateException(
                    "the point-of-interest manager identity is closed");
            }
            return;
        }
        if (level == null) {
            if (enabled) {
                throw new IllegalStateException(
                    "the point-of-interest manager identity is unbound");
            }
            return;
        }
        long incarnation = EntityTickOwnership.worldIncarnationOfLevel(level);
        if (incarnation <= 0L) {
            return;
        }
        ServerLevel captured = level;
        boolean bound = binding.bind(
            EntityTickOwnership.worldIdOfLevel(captured), incarnation, manager,
            () -> !bridge.bridge$isClosed() && bridge.bridge$ownerLevel() == captured);
        if (!bound && enabled) {
            throw new IllegalStateException(
                "the point-of-interest section identity does not match the manager");
        }
    }
}
