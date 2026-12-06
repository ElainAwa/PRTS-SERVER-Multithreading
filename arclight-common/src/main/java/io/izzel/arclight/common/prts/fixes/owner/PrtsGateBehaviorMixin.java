/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsBrainConflictAccess;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsMemoryModuleIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.GateBehavior;
import net.minecraft.world.entity.ai.behavior.ShufflingList;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Replaces Stream pipelines in GateBehavior tryStart/doStop and supplies a stream-free tick path
 * invoked when no villager gossip trade gate is active, leaving tickOrStop bytecode intact for ASM. */
@Mixin(GateBehavior.class)
public abstract class PrtsGateBehaviorMixin<E extends LivingEntity>
        implements PrtsBrainConflictAccess.GateFastTick<E> {

    @Shadow
    @Final
    private Map<MemoryModuleType<?>, MemoryStatus> entryCondition;

    @Shadow
    @Final
    private Set<MemoryModuleType<?>> exitErasedMemories;

    @Shadow
    @Final
    private GateBehavior.OrderPolicy orderPolicy;

    @Shadow
    @Final
    private GateBehavior.RunningPolicy runningPolicy;

    @Shadow
    @Final
    private ShufflingList<BehaviorControl<? super E>> behaviors;

    @Shadow
    private Behavior.Status status;

    @Shadow
    public abstract void doStop(ServerLevel level, E entity, long gameTime);

    @Unique
    private MemoryModuleType<?>[] prts$reqTypes;

    @Unique
    private MemoryStatus[] prts$reqStatuses;

    @Unique
    private int[] prts$reqSlots;

    @Unique
    private byte[] prts$reqCodes;

    @Unique
    private MemoryModuleType<?>[] prts$exitEraseArr;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void prts$flattenGateConditions(CallbackInfo ci) {
        int size = this.entryCondition == null ? 0 : this.entryCondition.size();
        MemoryModuleType<?>[] types = new MemoryModuleType<?>[size];
        MemoryStatus[] statuses = new MemoryStatus[size];
        int[] slots = new int[size];
        byte[] codes = new byte[size];
        boolean allIndexed = true;
        int i = 0;
        if (size > 0) {
            for (Map.Entry<MemoryModuleType<?>, MemoryStatus> e : this.entryCondition.entrySet()) {
                MemoryModuleType<?> t = e.getKey();
                MemoryStatus st = e.getValue();
                types[i] = t;
                statuses[i] = st;
                if (t instanceof PrtsMemoryModuleIndex indexed) {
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
        this.prts$exitEraseArr = this.exitErasedMemories == null || this.exitErasedMemories.isEmpty()
            ? new MemoryModuleType<?>[0]
            : this.exitErasedMemories.toArray(new MemoryModuleType<?>[0]);
    }

    @Unique
    private boolean prts$checkEntry(E entity) {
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
        MemoryStatus[] statuses = this.prts$reqStatuses;
        for (int i = 0; i < types.length; i++) {
            if (!brain.checkMemory(types[i], statuses[i])) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    @Unique
    private List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> prts$rawEntries() {
        return ((PrtsBrainConflictAccess.ShufflingListAccess<BehaviorControl<? super E>>) (Object) this.behaviors)
            .prts$entries();
    }

    @Inject(method = "tryStart", at = @At("HEAD"), cancellable = true)
    private void prts$fastTryStart(ServerLevel level, E entity, long gameTime,
                                   CallbackInfoReturnable<Boolean> cir) {
        if (this.prts$reqTypes == null) {
            return;
        }
        if (!this.prts$checkEntry(entity)) {
            cir.setReturnValue(false);
            return;
        }
        this.status = Behavior.Status.RUNNING;
        this.orderPolicy.apply(this.behaviors);
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> list = this.prts$rawEntries();
        int len = list.size();
        if (this.runningPolicy == GateBehavior.RunningPolicy.RUN_ONE) {
            for (int i = 0; i < len; i++) {
                BehaviorControl<? super E> b = list.get(i).getData();
                if (b.getStatus() == Behavior.Status.STOPPED && b.tryStart(level, entity, gameTime)) {
                    break;
                }
            }
        } else {
            for (int i = 0; i < len; i++) {
                BehaviorControl<? super E> b = list.get(i).getData();
                if (b.getStatus() == Behavior.Status.STOPPED) {
                    b.tryStart(level, entity, gameTime);
                }
            }
        }
        cir.setReturnValue(true);
    }

    @Inject(method = "doStop", at = @At("HEAD"), cancellable = true)
    private void prts$fastDoStop(ServerLevel level, E entity, long gameTime, CallbackInfo ci) {
        if (this.prts$exitEraseArr == null) {
            return;
        }
        this.status = Behavior.Status.STOPPED;
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> list = this.prts$rawEntries();
        int len = list.size();
        for (int i = 0; i < len; i++) {
            BehaviorControl<? super E> b = list.get(i).getData();
            if (b.getStatus() == Behavior.Status.RUNNING) {
                b.doStop(level, entity, gameTime);
            }
        }
        Brain<?> brain = entity.getBrain();
        MemoryModuleType<?>[] erase = this.prts$exitEraseArr;
        for (int i = 0; i < erase.length; i++) {
            brain.eraseMemory(erase[i]);
        }
        ci.cancel();
    }

    @Override
    public void prts$fastTickOrStop(ServerLevel level, E entity, long gameTime) {
        List<ShufflingList.WeightedEntry<BehaviorControl<? super E>>> list = this.prts$rawEntries();
        int len = list.size();
        boolean anyRunning = false;
        for (int i = 0; i < len; i++) {
            BehaviorControl<? super E> b = list.get(i).getData();
            if (b.getStatus() == Behavior.Status.RUNNING) {
                b.tickOrStop(level, entity, gameTime);
                if (b.getStatus() == Behavior.Status.RUNNING) {
                    anyRunning = true;
                }
            }
        }
        if (!anyRunning) {
            this.doStop(level, entity, gameTime);
        }
    }
}
