/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsBrainConflictAccess;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsMemoryModuleIndex;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Optional;

/** Flattens Behavior.entryCondition into dense slot indices at construction so per-tick memory
 * checks read Brain's memory array directly without virtual calls or CallbackInfoReturnable. */
@Mixin(Behavior.class)
public abstract class PrtsBehaviorFastCheckMixin<E extends LivingEntity> {

    @Shadow
    @Final
    protected Map<MemoryModuleType<?>, MemoryStatus> entryCondition;

    @Unique
    private MemoryModuleType<?>[] prts$reqTypes;

    @Unique
    private MemoryStatus[] prts$reqStatuses;

    @Unique
    private int[] prts$reqSlots;

    @Unique
    private byte[] prts$reqCodes;

    @Inject(method = "<init>(Ljava/util/Map;II)V", at = @At("TAIL"))
    private void prts$flattenEntryCondition(Map<MemoryModuleType<?>, MemoryStatus> conditions,
                                            int minDuration, int maxDuration, CallbackInfo ci) {
        int size = this.entryCondition == null ? 0 : this.entryCondition.size();
        MemoryModuleType<?>[] types = new MemoryModuleType<?>[size];
        MemoryStatus[] statuses = new MemoryStatus[size];
        int[] slots = new int[size];
        byte[] codes = new byte[size];
        boolean allIndexed = true;
        int i = 0;
        if (size > 0) {
            for (Map.Entry<MemoryModuleType<?>, MemoryStatus> entry : this.entryCondition.entrySet()) {
                MemoryModuleType<?> key = entry.getKey();
                MemoryStatus st = entry.getValue();
                types[i] = key;
                statuses[i] = st;
                if (key instanceof PrtsMemoryModuleIndex indexed) {
                    slots[i] = indexed.prts$memoryIndex();
                } else {
                    allIndexed = false;
                }
                codes[i] = st == MemoryStatus.VALUE_PRESENT ? (byte) 1
                    : (st == MemoryStatus.VALUE_ABSENT ? (byte) 2 : (byte) 0);
                i++;
            }
        }
        this.prts$reqTypes = types;
        this.prts$reqStatuses = statuses;
        this.prts$reqSlots = allIndexed ? slots : null;
        this.prts$reqCodes = codes;
    }

    /** @author PRTS @reason Direct dense memory-array check avoiding CallbackInfoReturnable allocation. */
    @Overwrite
    protected boolean hasRequiredMemories(E entity) {
        int[] slots = this.prts$reqSlots;
        Brain<?> brain = entity.getBrain();
        if (slots != null && brain instanceof PrtsBrainConflictAccess fastBrain) {
            Optional<? extends ExpirableValue<?>>[] arr = fastBrain.prts$memoryArray();
            if (arr != null) {
                byte[] codes = this.prts$reqCodes;
                for (int i = 0; i < slots.length; i++) {
                    int s = slots[i];
                    Optional<? extends ExpirableValue<?>> opt = s < arr.length ? arr[s] : null;
                    if (opt == null) {
                        return false;
                    }
                    byte code = codes[i];
                    if ((code == 1 && opt.isEmpty()) || (code == 2 && opt.isPresent())) {
                        return false;
                    }
                }
                return true;
            }
        }
        MemoryModuleType<?>[] types = this.prts$reqTypes;
        if (types != null) {
            MemoryStatus[] statuses = this.prts$reqStatuses;
            for (int i = 0; i < types.length; i++) {
                if (!brain.checkMemory(types[i], statuses[i])) {
                    return false;
                }
            }
            return true;
        }
        for (Map.Entry<MemoryModuleType<?>, MemoryStatus> entry : this.entryCondition.entrySet()) {
            if (!brain.checkMemory(entry.getKey(), entry.getValue())) {
                return false;
            }
        }
        return true;
    }
}
