/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

import java.util.Set;

/** The read nodes of the first native slice: the path search the navigation would run at its next
 * delayed recomputation and the ordinary start search of the move-to-target behavior. The host
 * freezes the request, the region and a task-local finder before the wave; the node only searches,
 * and the original method keeps its early return, its profiler scope and every write-back. A plan
 * that cannot be frozen exactly is absent, and the row stays the whole body. */
public final class NativePathNode {

    /** The region offset the delayed recomputation uses when it builds its navigation region. */
    private static final int REGION_OFFSET = 8;
    /** The recomputation window the navigation enforces between two searches. */
    private static final long RECOMPUTE_WINDOW = 20L;

    /** One frozen search: the request the host calls with, the mob it was planned for, the region it
     * reads, its own finder, and whether it predicts the ordinary start search instead of a delayed
     * recomputation. */
    public record Plan(NativePathRequest request, PathNavigationRegion region, PathFinder finder,
                       Mob mob, boolean ordinary) {
    }

    private NativePathNode() {
    }

    /** The plan of one delayed recomputation, or null when this row has no search the wave may take:
     * another navigation family, a non-walk evaluator, no delayed recomputation, a search window the
     * navigation would refuse, an unloaded target chunk or a target the ground adjustment moves. */
    public static Plan plan(ServerLevel level, Mob mob) {
        if (level == null || mob == null) {
            return null;
        }
        PathNavigation navigation = mob.getNavigation();
        if (!(navigation instanceof GroundPathNavigation)) {
            return null;
        }
        if (!(navigation instanceof NativePathState state)) {
            return null;
        }
        if (!state.prts$hasDelayedRecomputation()) {
            return null;
        }
        if (mob.getY() < (double) level.getMinBuildHeight()) {
            return null;
        }
        if (!(mob.onGround() || mob.isInLiquid() || mob.isPassenger())) {
            return null;
        }
        BlockPos target = state.prts$targetPos();
        if (target == null) {
            return null;
        }
        if (level.getGameTime() - state.prts$timeLastRecompute() <= RECOMPUTE_WINDOW) {
            return null;
        }
        NodeEvaluator evaluator = navigation.getNodeEvaluator();
        if (evaluator == null || evaluator.getClass() != WalkNodeEvaluator.class) {
            return null;
        }
        Set<BlockPos> targets = groundTargets(level, target);
        if (targets == null || targets.isEmpty()) {
            return null;
        }
        Path path = navigation.getPath();
        if (path != null && !path.isDone() && targets.contains(state.prts$targetPos())) {
            return null;
        }
        float followRange = (float) mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        return freeze(level, navigation, mob, evaluator, targets, followRange,
            state.prts$reachRange(), state, false);
    }

    /** The plan of the ordinary start search of the move-to-target behavior, or null when this row's
     * first search is not that one: a delayed recomputation is pending, a position memory is already
     * present, the walk target is reached or tracked by an entity, the ground navigation cannot
     * update, or the target chunk is not loaded. The body searches this exact request later. */
    public static Plan planStartSearch(ServerLevel level, Mob mob) {
        if (level == null || mob == null) {
            return null;
        }
        PathNavigation navigation = mob.getNavigation();
        if (!(navigation instanceof GroundPathNavigation)) {
            return null;
        }
        if (!(navigation instanceof NativePathState state)) {
            return null;
        }
        NodeEvaluator evaluator = navigation.getNodeEvaluator();
        if (evaluator == null || evaluator.getClass() != WalkNodeEvaluator.class) {
            return null;
        }
        Brain<?> brain = mob.getBrain();
        BlockPos target = startTarget(state.prts$hasDelayedRecomputation(),
            mob.onGround() || mob.isInLiquid() || mob.isPassenger(), mob.getY(),
            level.getMinBuildHeight(), brain.hasMemoryValue(MemoryModuleType.PATH),
            brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null), mob.blockPosition());
        if (target == null) {
            return null;
        }
        Set<BlockPos> targets = groundTargets(level, target);
        if (targets == null || targets.size() != 1) {
            return null;
        }
        Path path = navigation.getPath();
        if (path != null && !path.isDone() && targets.contains(state.prts$targetPos())) {
            return null;
        }
        float followRange = (float) mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        return freeze(level, navigation, mob, evaluator, targets, followRange, 0, state, true);
    }

    /** The target an ordinary start search would use, or null when the first search of the body is
     * not the frozen single-position start. Pure over the inputs the adapter reads, so the refusal
     * conditions are testable without a live level. */
    static BlockPos startTarget(boolean delayedRecomputation, boolean canUpdatePath, double mobY,
                                int minBuildHeight, boolean pathMemory, WalkTarget walkTarget,
                                BlockPos mobPos) {
        if (delayedRecomputation) {
            return null;
        }
        if (!canUpdatePath || mobY < (double) minBuildHeight) {
            return null;
        }
        if (pathMemory || walkTarget == null
            || !(walkTarget.getTarget() instanceof BlockPosTracker tracker)) {
            return null;
        }
        BlockPos target = tracker.currentBlockPosition();
        if (target.distManhattan(mobPos) <= walkTarget.getCloseEnoughDist()) {
            return null;
        }
        return target;
    }

    /** Freezes one search exactly as the navigation would: the region radius follows the follow
     * range, the task evaluator copies the live flags and the finder copies the visited-node cap.
     * Null means the region or finder does not carry the state a staged search has to compare. */
    private static Plan freeze(ServerLevel level, PathNavigation navigation, Mob mob,
                               NodeEvaluator evaluator, Set<BlockPos> targets, float followRange,
                               int accuracy, NativePathState state, boolean ordinary) {
        BlockPos center = mob.blockPosition();
        int radius = (int) (followRange + (float) REGION_OFFSET);
        PathNavigationRegion region = new PathNavigationRegion(level,
            center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius));
        if (!(region instanceof NativePathRegionState regionState)) {
            return null;
        }
        PathFinder liveFinder = state.prts$pathFinder();
        if (!(liveFinder instanceof NativePathFinderState finderState)) {
            return null;
        }
        int maxVisitedNodes = finderState.prts$maxVisitedNodes();
        WalkNodeEvaluator taskEvaluator = new WalkNodeEvaluator();
        taskEvaluator.setCanPassDoors(evaluator.canPassDoors());
        taskEvaluator.setCanOpenDoors(evaluator.canOpenDoors());
        taskEvaluator.setCanFloat(evaluator.canFloat());
        taskEvaluator.setCanWalkOverFences(evaluator.canWalkOverFences());
        PathFinder finder = new PathFinder(taskEvaluator, maxVisitedNodes);
        NativePathRequest request = new NativePathRequest(navigation, mob, evaluator.getClass(),
            targets, followRange, accuracy, state.prts$maxVisitedNodesMultiplier(),
            maxVisitedNodes, evaluator.canPassDoors(), evaluator.canOpenDoors(), evaluator.canFloat(),
            evaluator.canWalkOverFences(), regionState, PathFinder.class,
            NativePathRequest.MobKey.of(mob));
        return new Plan(request, region, finder, mob, ordinary);
    }

    /** Runs the frozen search under the coverage the row was staged against: the world incarnation
     * and every bound chunk/section/revision must still match the live level immediately before and
     * after the one original search, or the row refuses instead of publishing a path read over
     * terrain that moved. */
    public static Path search(Plan plan, NativePathTerrain.Coverage terrain) {
        requireStableTerrain(terrain, "before");
        Path path = search(plan);
        requireStableTerrain(terrain, "after");
        return path;
    }

    /** Whether the staged terrain coverage is still the same live input; a missing chunk slot, a
     * replaced object, a moved revision or a moved world incarnation refuses the search. */
    static void requireStableTerrain(NativePathTerrain.Coverage terrain, String phase) {
        if (terrain == null || !terrain.stillValid()) {
            throw new IllegalStateException("the path terrain moved " + phase + " its search");
        }
    }

    /** Runs the frozen search; null is the original "no path" answer and is staged as one. */
    private static Path search(Plan plan) {
        NativePathRequest request = plan.request();
        return plan.finder().findPath(plan.region(), plan.mob(), request.targets(),
            request.maxRange(), request.accuracy(), request.searchDepthMultiplier());
    }

    /** The effective target of a ground navigation: the same ground adjustment the walk navigation
     * applies before it enters the region search, read through the same chunk the navigation uses.
     * A null answer means the target chunk is not loaded and the navigation would not search. */
    private static Set<BlockPos> groundTargets(ServerLevel level, BlockPos target) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(
            SectionPos.blockToSectionCoord(target.getX()), SectionPos.blockToSectionCoord(target.getZ()));
        if (chunk == null) {
            return null;
        }
        BlockPos pos = target;
        if (chunk.getBlockState(pos).isAir()) {
            BlockPos below = pos.below();
            while (below.getY() > level.getMinBuildHeight() && chunk.getBlockState(below).isAir()) {
                below = below.below();
            }
            if (below.getY() > level.getMinBuildHeight()) {
                return Set.of(below.above());
            }
            while (below.getY() < level.getMaxBuildHeight() && chunk.getBlockState(below).isAir()) {
                below = below.above();
            }
            pos = below;
        }
        if (!chunk.getBlockState(pos).isSolid()) {
            return Set.of(pos);
        }
        BlockPos above = pos.above();
        while (above.getY() < level.getMaxBuildHeight() && chunk.getBlockState(above).isSolid()) {
            above = above.above();
        }
        return Set.of(above);
    }
}
