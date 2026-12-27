/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Pair;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.VillagerGossipProgram;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityAdmissionPolicy;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsBrainConflictAccess;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsMemoryModuleIndex;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.memory.ExpirableValue;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.ai.sensing.SensorType;
import net.minecraft.world.entity.schedule.Activity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Flattens Brain per-tick behavior, sensor, and expiring-memory iteration into cached arrays while preserving vanilla execution order and mid-tick activity switches. */
@Mixin(Brain.class)
public abstract class PrtsBrainFastTickMixin<E extends LivingEntity> implements PrtsBrainConflictAccess {

    @Shadow
    @Final
    @Mutable
    private Map<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> memories;

    @Shadow
    @Final
    private Map<SensorType<? extends Sensor<? super E>>, Sensor<? super E>> sensors;

    @Shadow
    @Final
    private Map<Integer, Map<Activity, Set<BehaviorControl<? super E>>>> availableBehaviorsByPriority;

    @Shadow
    @Final
    private Set<Activity> activeActivities;

    @Shadow
    private Set<Activity> coreActivities;

    @Shadow
    public abstract <U> void eraseMemory(MemoryModuleType<U> type);

    @Unique
    private BehaviorControl<? super E>[] prts$allBehaviors;

    @Unique
    private Activity[] prts$allActivities;

    @Unique
    private BehaviorControl<? super E>[] prts$activeBehaviors;

    @Unique
    private Activity[] prts$activeActivitiesCache;

    @Unique
    private int[] prts$activeToAllIndex;

    @Unique
    private Sensor<? super E>[] prts$sensorArray;

    @Unique
    private final ArrayList<BehaviorControl<? super E>> prts$runningScratch = new ArrayList<>(8);

    @Unique
    private final ArrayList<MemoryModuleType<?>> prts$expiringKeys = new ArrayList<>(4);

    @Unique
    private boolean prts$allDirty = true;

    @Unique
    private boolean prts$activeDirty = true;

    @Unique
    private boolean prts$expiringInit;

    @Unique
    private Optional<Activity> prts$cachedNonCoreActivity;

    @Unique
    private Activity[] prts$activeActivityArray;

    @Unique
    private boolean prts$nonCoreDirty = true;

    @Unique
    private boolean prts$activeSetDirty = true;

    @Unique
    private int prts$conflictMask;

    @Unique
    private Optional<? extends ExpirableValue<?>>[] prts$memArr;

    @Unique
    private volatile boolean prts$hasNonVanillaAi;
    @Unique
    private int prts$aiCheckVersion;
    @Unique
    private boolean prts$cachedUntrustedAi;

    @Unique
    private boolean prts$hasNonVanillaSensors;

    @Unique
    @SuppressWarnings("unchecked")
    private void prts$syncMemorySlot(MemoryModuleType<?> type, Optional<? extends ExpirableValue<?>> val) {
        if (!(type instanceof PrtsMemoryModuleIndex indexed)) {
            return;
        }
        int idx = indexed.prts$memoryIndex();
        Optional<? extends ExpirableValue<?>>[] arr = this.prts$memArr;
        if (arr == null || idx >= arr.length) {
            int newLen = Math.max(128, Integer.highestOneBit(idx + 1) << 1);
            arr = arr == null ? new Optional[newLen] : java.util.Arrays.copyOf(arr, newLen);
            this.prts$memArr = arr;
        }
        arr[idx] = val;
    }

    @Unique
    private Optional<? extends ExpirableValue<?>> prts$fastMemorySlot(MemoryModuleType<?> type) {
        if (type instanceof PrtsMemoryModuleIndex indexed) {
            Optional<? extends ExpirableValue<?>>[] arr = this.prts$memArr;
            int idx = indexed.prts$memoryIndex();
            if (arr != null && idx < arr.length) {
                return arr[idx];
            }
            return null;
        }
        return this.memories.get(type);
    }

    @Unique
    private static int prts$conflictBit(MemoryModuleType<?> type) {
        if (type == MemoryModuleType.INTERACTION_TARGET) return BIT_INTERACTION_TARGET;
        if (type == MemoryModuleType.ATTACK_TARGET) return BIT_ATTACK_TARGET;
        if (type == MemoryModuleType.HURT_BY_ENTITY) return BIT_HURT_BY_ENTITY;
        if (type == MemoryModuleType.JOB_SITE) return BIT_JOB_SITE;
        if (type == MemoryModuleType.POTENTIAL_JOB_SITE) return BIT_POTENTIAL_JOB_SITE;
        if (type == MemoryModuleType.HOME) return BIT_HOME;
        if (type == MemoryModuleType.MEETING_POINT) return BIT_MEETING_POINT;
        return 0;
    }

    @Override
    public int prts$conflictMemoryMask() {
        return this.prts$conflictMask;
    }

    @Override
    public boolean prts$hasUntrustedForeignAi() {
        if (!this.prts$hasNonVanillaAi) {
            return false;
        }
        int ver = EntityAdmissionPolicy.aiPolicyVersion();
        if (this.prts$aiCheckVersion == ver) {
            return this.prts$cachedUntrustedAi;
        }
        boolean untrusted = false;
        if (this.sensors != null) {
            for (Sensor<? super E> sensor : this.sensors.values()) {
                if (sensor != null && !EntityAdmissionPolicy.isTrustedAiClass(sensor.getClass())) {
                    untrusted = true;
                    break;
                }
            }
        }
        if (!untrusted && this.availableBehaviorsByPriority != null) {
            outer:
            for (Map<Activity, Set<BehaviorControl<? super E>>> byAct : this.availableBehaviorsByPriority.values()) {
                for (Set<BehaviorControl<? super E>> controls : byAct.values()) {
                    for (BehaviorControl<? super E> control : controls) {
                        if (control != null && !EntityAdmissionPolicy.isTrustedAiClass(control.getClass())) {
                            untrusted = true;
                            break outer;
                        }
                    }
                }
            }
        }
        this.prts$cachedUntrustedAi = untrusted;
        this.prts$aiCheckVersion = ver;
        return untrusted;
    }

    @Override
    public Optional<? extends ExpirableValue<?>>[] prts$memoryArray() {
        return this.prts$memArr;
    }

    @Override
    public void prts$onMemoryChanged(MemoryModuleType<?> key,
                                     Optional<? extends ExpirableValue<?>> value) {
        this.prts$syncMemorySlot(key, value);
        int bit = prts$conflictBit(key);
        if (bit != 0) {
            if (value != null && value.isPresent()) {
                this.prts$conflictMask |= bit;
            } else {
                this.prts$conflictMask &= ~bit;
            }
        }
        if (this.prts$expiringInit && value != null && value.isPresent()
            && value.get().canExpire() && !this.prts$expiringKeys.contains(key)) {
            this.prts$expiringKeys.add(key);
        }
    }

    @Override
    public void prts$onMemoriesCleared() {
        this.prts$expiringKeys.clear();
        this.prts$conflictMask = 0;
        Optional<? extends ExpirableValue<?>>[] arr = this.prts$memArr;
        if (arr != null) {
            java.util.Arrays.fill(arr, null);
        }
    }

    // MemoryModuleType uses identity equality; wrapping Brain.memories in SyncedMemoriesMap keeps
    // the dense index array and conflict mask synchronized across setMemoryInternal, clearMemories,
    // copyWithoutBehaviors, and direct map writes.
    @Inject(method = "<init>", at = @At("TAIL"))
    private void prts$useReferenceMemoriesMap(CallbackInfo ci) {
        if (this.memories != null && !(this.memories instanceof PrtsBrainConflictAccess.SyncedMemoriesMap)) {
            this.memories = new PrtsBrainConflictAccess.SyncedMemoriesMap(this.memories, this);
        }
        int mask = 0;
        if (this.memories != null) {
            for (Map.Entry<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> entry
                : this.memories.entrySet()) {
                MemoryModuleType<?> key = entry.getKey();
                Optional<? extends ExpirableValue<?>> opt = entry.getValue();
                this.prts$syncMemorySlot(key, opt);
                if (opt != null && opt.isPresent()) {
                    mask |= prts$conflictBit(key);
                }
            }
        }
        this.prts$conflictMask = mask;
        boolean foreignSensors = false;
        if (this.sensors != null) {
            for (Sensor<? super E> sensor : this.sensors.values()) {
                if (sensor != null && !EntityAdmissionPolicy.isCoreVanillaAiClass(sensor.getClass())) {
                    foreignSensors = true;
                    break;
                }
            }
        }
        this.prts$hasNonVanillaSensors = foreignSensors;
        if (foreignSensors) {
            this.prts$hasNonVanillaAi = true;
        }
    }

    @WrapMethod(method = "checkMemory(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;Lnet/minecraft/world/entity/ai/memory/MemoryStatus;)Z")
    private boolean prts$fastCheckMemory(MemoryModuleType<?> type, MemoryStatus status, Operation<Boolean> original) {
        Optional<? extends ExpirableValue<?>> opt = this.prts$fastMemorySlot(type);
        if (opt == null) {
            return false;
        }
        return status == MemoryStatus.REGISTERED
            || (status == MemoryStatus.VALUE_PRESENT && opt.isPresent())
            || (status == MemoryStatus.VALUE_ABSENT && opt.isEmpty());
    }

    @WrapMethod(method = "hasMemoryValue(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)Z")
    private boolean prts$fastHasMemoryValue(MemoryModuleType<?> type, Operation<Boolean> original) {
        Optional<? extends ExpirableValue<?>> opt = this.prts$fastMemorySlot(type);
        return opt != null && opt.isPresent();
    }

    @SuppressWarnings("unchecked")
    @WrapMethod(method = "getMemory(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)Ljava/util/Optional;")
    private <U> Optional<U> prts$fastGetMemory(MemoryModuleType<U> type, Operation<Optional<U>> original) {
        Optional<? extends ExpirableValue<?>> opt = this.prts$fastMemorySlot(type);
        if (opt == null) {
            throw new IllegalStateException("Unregistered memory fetched: " + type);
        }
        return opt.isEmpty() ? Optional.empty() : Optional.of((U) opt.get().getValue());
    }

    @SuppressWarnings("unchecked")
    @WrapMethod(method = "getMemoryInternal(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)Ljava/util/Optional;")
    private <U> Optional<U> prts$fastGetMemoryInternal(MemoryModuleType<U> type, Operation<Optional<U>> original) {
        Optional<? extends ExpirableValue<?>> opt = this.prts$fastMemorySlot(type);
        if (opt == null) {
            return null;
        }
        return opt.isEmpty() ? Optional.empty() : Optional.of((U) opt.get().getValue());
    }

    @SuppressWarnings("unchecked")
    @Unique
    private void prts$rebuildAllBehaviors() {
        ArrayList<BehaviorControl<? super E>> list = new ArrayList<>(32);
        ArrayList<Activity> acts = new ArrayList<>(32);
        for (Map<Activity, Set<BehaviorControl<? super E>>> byAct : this.availableBehaviorsByPriority.values()) {
            for (Map.Entry<Activity, Set<BehaviorControl<? super E>>> entry : byAct.entrySet()) {
                Activity act = entry.getKey();
                for (BehaviorControl<? super E> control : entry.getValue()) {
                    list.add(control);
                    acts.add(act);
                }
            }
        }
        this.prts$allBehaviors = list.toArray(new BehaviorControl[0]);
        this.prts$allActivities = acts.toArray(new Activity[0]);
        this.prts$allDirty = false;
        this.prts$activeDirty = true;
    }

    @SuppressWarnings("unchecked")
    @Unique
    private void prts$rebuildActiveBehaviors() {
        if (this.prts$allDirty || this.prts$allBehaviors == null) {
            this.prts$rebuildAllBehaviors();
        }
        BehaviorControl<? super E>[] all = this.prts$allBehaviors;
        Activity[] acts = this.prts$allActivities;
        int count = 0;
        for (int i = 0; i < all.length; i++) {
            if (this.activeActivities.contains(acts[i])) {
                count++;
            }
        }
        BehaviorControl<? super E>[] active = new BehaviorControl[count];
        Activity[] activeActs = new Activity[count];
        int[] mapToAll = new int[count];
        int pos = 0;
        for (int i = 0; i < all.length; i++) {
            if (this.activeActivities.contains(acts[i])) {
                active[pos] = all[i];
                activeActs[pos] = acts[i];
                mapToAll[pos] = i;
                pos++;
            }
        }
        this.prts$activeBehaviors = active;
        this.prts$activeActivitiesCache = activeActs;
        this.prts$activeToAllIndex = mapToAll;
        this.prts$activeDirty = false;
    }

    @Inject(method = "addActivityAndRemoveMemoriesWhenStopped", at = @At("TAIL"))
    private void prts$invalidateOnAddActivity(Activity activity,
                                              ImmutableList<? extends Pair<Integer, ? extends BehaviorControl<? super E>>> tasks,
                                              Set<Pair<MemoryModuleType<?>, MemoryStatus>> conditions,
                                              Set<MemoryModuleType<?>> memoriesToErase,
                                              CallbackInfo ci) {
        this.prts$allDirty = true;
        this.prts$activeDirty = true;
        if (tasks != null) {
            for (int i = 0; i < tasks.size(); i++) {
                BehaviorControl<? super E> control = tasks.get(i).getSecond();
                if (control != null && !EntityAdmissionPolicy.isCoreVanillaAiClass(control.getClass())) {
                    this.prts$hasNonVanillaAi = true;
                    this.prts$aiCheckVersion = 0;
                    break;
                }
            }
        }
    }

    @Inject(method = "removeAllBehaviors", at = @At("TAIL"))
    private void prts$invalidateOnRemoveAll(CallbackInfo ci) {
        this.prts$allDirty = true;
        this.prts$activeDirty = true;
        this.prts$hasNonVanillaAi = this.prts$hasNonVanillaSensors;
        this.prts$aiCheckVersion = 0;
    }

    @Inject(method = "setActiveActivity", at = @At("TAIL"))
    private void prts$invalidateOnActiveChange(Activity activity, CallbackInfo ci) {
        this.prts$activeDirty = true;
        this.prts$nonCoreDirty = true;
        this.prts$activeSetDirty = true;
    }

    @Inject(method = "setCoreActivities", at = @At("TAIL"))
    private void prts$invalidateOnCoreChange(Set<Activity> core, CallbackInfo ci) {
        this.prts$nonCoreDirty = true;
    }

    @WrapMethod(method = "isActive(Lnet/minecraft/world/entity/schedule/Activity;)Z")
    private boolean prts$fastIsActive(Activity activity, Operation<Boolean> original) {
        Activity[] arr = this.prts$activeActivityArray;
        if (this.prts$activeSetDirty || arr == null) {
            arr = this.activeActivities.toArray(new Activity[0]);
            this.prts$activeActivityArray = arr;
            this.prts$activeSetDirty = false;
        }
        for (int i = 0; i < arr.length; i++) {
            Activity active = arr[i];
            if (active == activity || (active != null && active.equals(activity))) {
                return true;
            }
        }
        return false;
    }

    @WrapMethod(method = "getActiveNonCoreActivity()Ljava/util/Optional;")
    private Optional<Activity> prts$fastGetActiveNonCoreActivity(Operation<Optional<Activity>> original) {
        if (this.prts$nonCoreDirty || this.prts$cachedNonCoreActivity == null) {
            Optional<Activity> found = Optional.empty();
            for (Activity act : this.activeActivities) {
                if (!this.coreActivities.contains(act)) {
                    found = Optional.of(act);
                    break;
                }
            }
            this.prts$cachedNonCoreActivity = found;
            this.prts$nonCoreDirty = false;
        }
        return this.prts$cachedNonCoreActivity;
    }

    @Inject(method = "clearMemories", at = @At("TAIL"))
    private void prts$clearExpiringMemories(CallbackInfo ci) {
        this.prts$expiringKeys.clear();
        this.prts$conflictMask = 0;
    }

    // Replaces TreeMap/HashMap triple traversal with flat array scan in identical priority order;
    // falls back via allBehaviors if a behavior switches activeActivities mid-loop.
    @Inject(method = "startEachNonRunningBehavior", at = @At("HEAD"), cancellable = true)
    private void prts$fastStartEachNonRunningBehavior(ServerLevel level, E entity, CallbackInfo ci) {
        long gameTime = level.getGameTime();
        if (this.prts$activeDirty || this.prts$activeBehaviors == null) {
            this.prts$rebuildActiveBehaviors();
        }
        BehaviorControl<? super E>[] active = this.prts$activeBehaviors;
        int[] toAll = this.prts$activeToAllIndex;
        for (int i = 0; i < active.length; i++) {
            BehaviorControl<? super E> control = active[i];
            if (control.getStatus() == Behavior.Status.STOPPED) {
                control.tryStart(level, entity, gameTime);
                if (this.prts$activeDirty || this.prts$allDirty) {
                    if (this.prts$allDirty || this.prts$allBehaviors == null) {
                        this.prts$rebuildAllBehaviors();
                    }
                    BehaviorControl<? super E>[] all = this.prts$allBehaviors;
                    Activity[] allActs = this.prts$allActivities;
                    int nextAll = toAll[i] + 1;
                    for (int j = nextAll; j < all.length; j++) {
                        if (this.activeActivities.contains(allActs[j])) {
                            BehaviorControl<? super E> later = all[j];
                            if (later.getStatus() == Behavior.Status.STOPPED) {
                                later.tryStart(level, entity, gameTime);
                            }
                        }
                    }
                    ci.cancel();
                    return;
                }
            }
        }
        ci.cancel();
    }

    @Inject(method = "tickEachRunningBehavior", at = @At("HEAD"), cancellable = true)
    private void prts$fastTickEachRunningBehavior(ServerLevel level, E entity, CallbackInfo ci) {
        long gameTime = level.getGameTime();
        if (this.prts$allDirty || this.prts$allBehaviors == null) {
            this.prts$rebuildAllBehaviors();
        }
        BehaviorControl<? super E>[] all = this.prts$allBehaviors;
        ArrayList<BehaviorControl<? super E>> scratch = this.prts$runningScratch;
        scratch.clear();
        for (int i = 0; i < all.length; i++) {
            BehaviorControl<? super E> control = all[i];
            if (control.getStatus() == Behavior.Status.RUNNING) {
                scratch.add(control);
            }
        }
        int len = scratch.size();
        if (VillagerGossipProgram.active()) {
            prts$runGossipBrainLoop(scratch, 0, len, level, entity, gameTime);
        } else {
            for (int i = 0; i < len; i++) {
                BehaviorControl<? super E> control = scratch.get(i);
                if (control instanceof PrtsBrainConflictAccess.GateFastTick<?> gate) {
                    prts$tickGateFast(gate, level, entity, gameTime);
                } else {
                    control.tickOrStop(level, entity, gameTime);
                }
            }
            scratch.clear();
        }
        ci.cancel();
    }

    @SuppressWarnings("unchecked")
    @Unique
    private void prts$tickGateFast(PrtsBrainConflictAccess.GateFastTick<?> gate,
                                   ServerLevel level, E entity, long gameTime) {
        ((PrtsBrainConflictAccess.GateFastTick<E>) gate).prts$fastTickOrStop(level, entity, gameTime);
    }

    @Unique
    private void prts$runGossipBrainLoop(List<BehaviorControl<? super E>> list, int start, int len,
                                         ServerLevel level, E entity, long gameTime) {
        VillagerGossipProgram.enter(3);
        try {
            for (int i = start; i < len; i++) {
                BehaviorControl<? super E> control = list.get(i);
                if ((this.prts$conflictMask & BIT_INTERACTION_TARGET) == 0
                    && control instanceof PrtsBrainConflictAccess.GateFastTick<?> gate) {
                    prts$tickGateFast(gate, level, entity, gameTime);
                } else {
                    control.tickOrStop(level, entity, gameTime);
                }
                if (VillagerGossipProgram.suspended()) {
                    int next = i + 1;
                    if (next < len) {
                        List<BehaviorControl<? super E>> remaining =
                            new ArrayList<>(list.subList(next, len));
                        VillagerGossipProgram.deferBrain(() -> prts$runGossipBrainLoop(
                            remaining, 0, remaining.size(), level, entity, gameTime));
                    }
                    return;
                }
            }
        } finally {
            VillagerGossipProgram.leave(3);
            if (list == this.prts$runningScratch) {
                list.clear();
            }
        }
    }

    @Inject(method = "getRunningBehaviors", at = @At("HEAD"), cancellable = true)
    private void prts$fastGetRunningBehaviors(CallbackInfoReturnable<List<BehaviorControl<? super E>>> cir) {
        if (this.prts$allDirty || this.prts$allBehaviors == null) {
            this.prts$rebuildAllBehaviors();
        }
        BehaviorControl<? super E>[] all = this.prts$allBehaviors;
        List<BehaviorControl<? super E>> result = new ObjectArrayList<>();
        for (int i = 0; i < all.length; i++) {
            BehaviorControl<? super E> control = all[i];
            if (control.getStatus() == Behavior.Status.RUNNING) {
                result.add(control);
            }
        }
        cir.setReturnValue(result);
    }

    @SuppressWarnings("unchecked")
    @Inject(method = "tickSensors", at = @At("HEAD"), cancellable = true)
    private void prts$fastTickSensors(ServerLevel level, E entity, CallbackInfo ci) {
        Sensor<? super E>[] arr = this.prts$sensorArray;
        if (arr == null || arr.length != this.sensors.size()) {
            arr = this.sensors.values().toArray(new Sensor[0]);
            this.prts$sensorArray = arr;
        }
        for (int i = 0; i < arr.length; i++) {
            arr[i].tick(level, entity);
        }
        ci.cancel();
    }

    @Inject(method = "forgetOutdatedMemories", at = @At("HEAD"), cancellable = true)
    private void prts$fastForgetOutdatedMemories(CallbackInfo ci) {
        if (!this.prts$expiringInit) {
            this.prts$expiringKeys.clear();
            for (Map.Entry<MemoryModuleType<?>, Optional<? extends ExpirableValue<?>>> entry
                : this.memories.entrySet()) {
                Optional<? extends ExpirableValue<?>> opt = entry.getValue();
                if (opt.isPresent() && opt.get().canExpire()) {
                    this.prts$expiringKeys.add(entry.getKey());
                }
            }
            this.prts$expiringInit = true;
        }
        ArrayList<MemoryModuleType<?>> keys = this.prts$expiringKeys;
        for (int i = 0; i < keys.size(); ) {
            MemoryModuleType<?> type = keys.get(i);
            Optional<? extends ExpirableValue<?>> opt = this.prts$fastMemorySlot(type);
            if (opt == null || opt.isEmpty()) {
                keys.remove(i);
                continue;
            }
            ExpirableValue<?> value = opt.get();
            if (!value.canExpire()) {
                keys.remove(i);
                continue;
            }
            if (value.hasExpired()) {
                this.eraseMemory(type);
                value.tick();
                keys.remove(i);
                continue;
            }
            value.tick();
            i++;
        }
        ci.cancel();
    }
}
