/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.ShufflingList;
import net.minecraft.world.entity.ai.memory.ExpirableValue;

import java.util.List;
import java.util.Optional;

/** Fast Brain memory-array, conflict-mask, and stream-free behavior accessors for entity workers. */
public interface PrtsBrainConflictAccess {

    int BIT_INTERACTION_TARGET = 1 << 0;
    int BIT_ATTACK_TARGET = 1 << 1;
    int BIT_HURT_BY_ENTITY = 1 << 2;
    int BIT_JOB_SITE = 1 << 3;
    int BIT_POTENTIAL_JOB_SITE = 1 << 4;
    int BIT_HOME = 1 << 5;
    int BIT_MEETING_POINT = 1 << 6;

    int prts$conflictMemoryMask();

    Optional<? extends ExpirableValue<?>>[] prts$memoryArray();

    /** Direct read-only view of ShufflingList.entries to bypass Stream pipeline allocations. */
    interface ShufflingListAccess<U> {
        List<ShufflingList.WeightedEntry<U>> prts$entries();
    }

    /** Stream-free tickOrStop hook on GateBehavior when the villager gossip gate is inactive. */
    interface GateFastTick<E extends LivingEntity> {
        void prts$fastTickOrStop(ServerLevel level, E entity, long gameTime);
    }
}
