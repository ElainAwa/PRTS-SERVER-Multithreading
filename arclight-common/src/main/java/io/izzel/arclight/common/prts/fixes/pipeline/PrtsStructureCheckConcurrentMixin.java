/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import it.unimi.dsi.fastutil.longs.Long2BooleanFunction;
import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2BooleanMaps;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Makes {@link StructureCheck}'s per-world chunk and placement caches safe under concurrent
 * {@code STRUCTURE_STARTS} and {@code STRUCTURE_REFERENCES} generation without holding locks across
 * heavy biome-sampling checks.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(StructureCheck.class)
public abstract class PrtsStructureCheckConcurrentMixin {

    @Shadow
    @Final
    @Mutable
    private Long2ObjectMap<Object2IntMap<Structure>> loadedChunks;

    @Shadow
    @Final
    @Mutable
    private Map<Structure, Long2BooleanMap> featureChecks;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$makeStructureCachesConcurrent(CallbackInfo ci) {
        this.loadedChunks = Long2ObjectMaps.synchronize(this.loadedChunks);
        this.featureChecks = new ConcurrentHashMap<>();
    }

    @WrapOperation(
        method = "checkStart",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
        require = 1)
    private Object prts$synchronizedFeatureCheckMap(
            Map<Structure, Long2BooleanMap> map,
            Object key,
            Function<Structure, Long2BooleanMap> factory,
            Operation<Object> original) {
        return map.computeIfAbsent((Structure) key,
            ignored -> Long2BooleanMaps.synchronize(new Long2BooleanOpenHashMap()));
    }

    @WrapOperation(
        method = "checkStart",
        at = @At(
            value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/Long2BooleanMap;computeIfAbsent(JLit/unimi/dsi/fastutil/longs/Long2BooleanFunction;)Z",
            remap = false),
        require = 1)
    private boolean prts$computeFeatureCheckUnlocked(
            Long2BooleanMap map,
            long chunkLong,
            Long2BooleanFunction compute,
            Operation<Boolean> original) {
        synchronized (map) {
            if (map.containsKey(chunkLong)) {
                return map.get(chunkLong);
            }
        }
        boolean result = compute.get(chunkLong);
        synchronized (map) {
            map.put(chunkLong, result);
        }
        return result;
    }

    @WrapMethod(method = "checkStructureInfo")
    private StructureCheckResult prts$syncCheckStructureInfo(
            Object2IntMap<Structure> structures,
            Structure structure,
            boolean skipKnownStructures,
            Operation<StructureCheckResult> original) {
        synchronized (this.loadedChunks) {
            return original.call(structures, structure, skipKnownStructures);
        }
    }
}
