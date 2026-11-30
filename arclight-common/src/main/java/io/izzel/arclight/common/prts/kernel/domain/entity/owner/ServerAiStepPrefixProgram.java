/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.npc.Villager;

import java.util.Set;

/** Runs the {@code Mob.serverAiStep} prefix through the one program entry the transformed host
 * calls: with a bound owner context the prefix is declared as one segment, without one the host
 * stage runs exactly as before. The type and its host entry are public because the transformed
 * {@code net.minecraft.world.entity.Mob} lives in another module and package. */
public final class ServerAiStepPrefixProgram {

    private static final EntityUpdateSegmentPolicy.Segment SEGMENT =
        EntityUpdateSegmentPolicy.Segment.SERVER_AI_STEP_PREFIX;
    private static final Set<EntityUpdateSegmentPolicy.Segment> DECLARED = Set.of(SEGMENT);

    private ServerAiStepPrefixProgram() {
    }

    /** The single entry the transformed host calls; a missing or mismatched context delegates. */
    public static ProfilerFiller run(Mob mob) {
        EntityUpdateProgramContext context = EntityUpdateProgramContext.current();
        boolean matches = context != null && context.matches(mob);
        return run(context, matches, (NavigationSectionStages) mob);
    }

    static ProfilerFiller run(EntityUpdateProgramContext context, boolean identityMatches,
                              NavigationSectionStages stages) {
        if (context == null || !identityMatches || !EntityUpdateSegmentPolicy.admitsWorker(DECLARED)) {
            return stages.prts$serverAiStepPrefix();
        }
        if (!context.enterSegment(SEGMENT)) {
            throw new IllegalStateException("prefix segment entered twice for one owner row");
        }
        try {
            ProfilerFiller profiler = stages.prts$serverAiStepPrefix();
            context.noteSegmentExecuted(SEGMENT);
            return profiler;
        } finally {
            context.leaveSegment(SEGMENT);
        }
    }

    /** Whether one row can declare this prefix: a villager with empty selectors, or an explicitly
     * admitted cow whose selector block is covered by the same prefix stage. */
    static boolean admits(Mob mob) {
        if (mob == null || mob.isNoAi()) {
            return false;
        }
        if (mob instanceof Villager
            && !selectorsClear(mob.goalSelector, mob.targetSelector)) {
            return false;
        }
        if (!OwnerTypeAdmission.admits(mob)) {
            return false;
        }
        return EntityUpdateSegmentPolicy.admitsWorker(DECLARED);
    }

    /** The villager selector condition the declaration pass and the body pass both re-read: a goal
     * queued in either selector, even one that would never start, keeps the row on the host. */
    static boolean selectorsClear(GoalSelector goals, GoalSelector targets) {
        return goals.getAvailableGoals().isEmpty() && targets.getAvailableGoals().isEmpty();
    }
}
