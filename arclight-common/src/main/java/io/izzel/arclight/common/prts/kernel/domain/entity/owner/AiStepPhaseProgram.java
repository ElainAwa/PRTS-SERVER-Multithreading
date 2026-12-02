/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.entity.LivingEntity;

/** The one entry the transformed AI step calls at its phase boundary. With no split batch bound the
 * phase-B stage runs inline exactly as before; inside a phase-A pass it is deferred to the seat pump
 * so the read wave can close before any movement result is consumed. */
public final class AiStepPhaseProgram {

    private AiStepPhaseProgram() {
    }

    /** Runs the original AI invocation inline or saves it as the first caller continuation. */
    public static void invokeServerAi(LivingEntity actor) {
        LivingEntityAiStepStages stages = (LivingEntityAiStepStages) actor;
        if (!NativeMovePhaseContext.deferAi(actor, stages::prts$invokeServerAi)) {
            stages.prts$invokeServerAi();
        }
    }

    /** Saves the normal post-AI entry behind a suspended invocation. */
    public static void afterServerAi(LivingEntity actor, int entry) {
        LivingEntityAiStepStages stages = (LivingEntityAiStepStages) actor;
        if (entry == 0 && NativeMovePhaseContext.aiPending(actor)) {
            NativeMovePhaseContext.defer(actor, () -> stages.prts$aiStepPhaseA(entry));
        } else {
            stages.prts$aiStepPhaseA(entry);
        }
    }

    /** Runs phase B inline unless a phase-A batch pass has claimed it. The host-seat path calls the
     * stage directly; the approved stable-read checkpoint is applied by the seat pump for rows that
     * actually enter a split batch. A product build with no split body never calls this entry. */
    public static void run(LivingEntity entity) {
        LivingEntityAiStepStages stages = (LivingEntityAiStepStages) entity;
        if (!NativeMovePhaseContext.defer(stages, stages::prts$aiStepPhaseB)) {
            stages.prts$aiStepPhaseB();
        }
    }

    /** Runs the original pickup successor unless the split update must first complete movement. */
    public static void runLooting(net.minecraft.world.entity.Mob entity) {
        runLooting((MobTickTailStages) entity);
    }

    static void runLooting(MobTickTailStages stages) {
        if (!NativeMovePhaseContext.defer(stages, stages::prts$aiStepLooting)) {
            stages.prts$aiStepLooting();
        }
    }
}
