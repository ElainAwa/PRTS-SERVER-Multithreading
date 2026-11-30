/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.Villager;

/** Preserves inherited native successors when movement is suspended inside the superclass update. */
public final class InheritedTickProgram {
    /** The original age update following the mob AI step. */
    public interface AgeStage {
        /** Executes the extracted original age update. */
        void prts$ageStepTail();
    }

    /** The original animal update following the age update. */
    public interface AnimalStage {
        /** Executes the extracted original animal update. */
        void prts$animalStepTail();
    }

    /** The original villager update following the mob tick. */
    public interface VillagerStage {
        /** Executes the extracted original villager update. */
        void prts$villagerTickTail();
    }

    private InheritedTickProgram() {
    }

    /** Runs the age successor inline outside a suspended superclass call. */
    public static void run(AgeableMob entity) {
        runAge((AgeStage) entity);
    }

    static void runAge(AgeStage stage) {
        if (!NativeMovePhaseContext.defer(stage, stage::prts$ageStepTail)) {
            stage.prts$ageStepTail();
        }
    }

    /** Runs the animal successor inline outside a suspended superclass call. */
    public static void run(Animal entity) {
        runAnimal((AnimalStage) entity);
    }

    static void runAnimal(AnimalStage stage) {
        if (!NativeMovePhaseContext.defer(stage, stage::prts$animalStepTail)) {
            stage.prts$animalStepTail();
        }
    }

    /** Runs the villager successor inline outside a suspended superclass call. */
    public static void run(Villager entity) {
        runVillager((VillagerStage) entity);
    }

    static void runVillager(VillagerStage stage) {
        if (!NativeMovePhaseContext.defer(stage, stage::prts$villagerTickTail)) {
            stage.prts$villagerTickTail();
        }
    }
}
