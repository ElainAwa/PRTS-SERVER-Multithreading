/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.ShufflingList;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import java.util.List;
import java.util.Map;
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

    default boolean prts$hasUntrustedForeignAi() {
        return false;
    }

    Optional<? extends ExpirableValue<?>>[] prts$memoryArray();

    void prts$onMemoryChanged(MemoryModuleType<?> key, Optional<? extends ExpirableValue<?>> value);

    void prts$onMemoriesCleared();

    /** Reference-identity map that keeps Brain's dense memory array and conflict mask synchronized
     * even when vanilla methods such as {@code copyWithoutBehaviors} mutate {@code memories} directly. */
    final class SyncedMemoriesMap
            extends Reference2ObjectOpenHashMap<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> {

        private final PrtsBrainConflictAccess owner;

        public SyncedMemoriesMap(Map<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> initial,
                                 PrtsBrainConflictAccess owner) {
            super(initial, 0.5f);
            this.owner = owner;
        }

        @Override
        public Optional<? extends ExpirableValue<?>> put(MemoryModuleType<?> key,
                                                         Optional<? extends ExpirableValue<?>> value) {
            Optional<? extends ExpirableValue<?>> prev = super.put(key, value);
            if (owner != null) {
                owner.prts$onMemoryChanged(key, value);
            }
            return prev;
        }

        @Override
        public Optional<? extends ExpirableValue<?>> remove(Object key) {
            Optional<? extends ExpirableValue<?>> prev = super.remove(key);
            if (owner != null && key instanceof MemoryModuleType<?> type) {
                owner.prts$onMemoryChanged(type, null);
            }
            return prev;
        }

        @Override
        public void clear() {
            super.clear();
            if (owner != null) {
                owner.prts$onMemoriesCleared();
            }
        }
    }

    /** Direct read-only view of ShufflingList.entries to bypass Stream pipeline allocations. */
    interface ShufflingListAccess<U> {
        List<ShufflingList.WeightedEntry<U>> prts$entries();
    }

    /** Stream-free tickOrStop hook on GateBehavior when the villager gossip gate is inactive. */
    interface GateFastTick<E extends LivingEntity> {
        void prts$fastTickOrStop(ServerLevel level, E entity, long gameTime);
    }
}
