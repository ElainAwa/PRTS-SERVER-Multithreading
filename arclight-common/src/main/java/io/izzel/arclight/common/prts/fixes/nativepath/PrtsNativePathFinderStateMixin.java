/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.nativepath;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathFinderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.BinaryHeap;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Set;

/**
 * Exposes maxVisitedNodes and guards per-PathFinder findPath calls with an instance lock
 * plus exception-safe openSet/nodeEvaluator cleanup against cross-entity AI races.
 * Invariant: lock is strictly per PathFinder instance; done() runs in finally only on throw.
 */
@Mixin(PathFinder.class)
public abstract class PrtsNativePathFinderStateMixin implements NativePathFinderState {

    @Shadow
    @Final
    private int maxVisitedNodes;

    @Shadow
    @Final
    private NodeEvaluator nodeEvaluator;

    @Shadow
    @Final
    private BinaryHeap openSet;

    @Unique
    private final Object prts$pathLock = new Object();

    @Override
    public int prts$maxVisitedNodes() {
        return this.maxVisitedNodes;
    }

    @WrapMethod(method = "findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path prts$syncFindPath(PathNavigationRegion region, Mob mob, Set<BlockPos> targets,
                                   float maxRange, int accuracy, float searchDepthMultiplier,
                                   Operation<Path> original) {
        synchronized (this.prts$pathLock) {
            boolean threw = true;
            try {
                Path result = original.call(region, mob, targets, maxRange, accuracy, searchDepthMultiplier);
                threw = false;
                return result;
            } finally {
                if (this.openSet != null) {
                    this.openSet.clear();
                }
                if (threw && this.nodeEvaluator != null) {
                    try {
                        this.nodeEvaluator.done();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }
}
