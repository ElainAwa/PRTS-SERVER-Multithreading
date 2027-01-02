/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.neoforge.prts.kernel.PrtsSmartBlockEntityAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.function.Consumer;

/** Caches active (tick/lazyTick overriding) Create BlockEntityBehaviours per SmartBlockEntity so
 * no-op behaviours are skipped during server ticks, and exposes direct non-reflective field access
 * for passive kinetic relays. Runs at priority 1500 so it wraps cleanly outside addon snapshots. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.blockEntity.SmartBlockEntity", remap = false, priority = 1500)
public abstract class PrtsCreateSmartBlockEntityFastMixin extends BlockEntity implements PrtsSmartBlockEntityAccess {

    @Unique
    private static final String BEHAVIOUR_BASE_CLASS =
        "com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour";
    @Unique
    private static final String BRACKETED_BEHAVIOUR_CLASS =
        "com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour";
    @Unique
    private static final String PUMP_BE_CLASS =
        "com.simibubi.create.content.fluids.pump.PumpBlockEntity";
    @Unique
    private static final Object[] EMPTY_ACTIVE = new Object[0];

    @Unique
    private static final ClassValue<Boolean> PRTS_ACTIVE_BEHAVIOUR_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Method tick = type.getMethod("tick");
                if (!BEHAVIOUR_BASE_CLASS.equals(tick.getDeclaringClass().getName())) {
                    return Boolean.TRUE;
                }
                Method lazyTick = type.getMethod("lazyTick");
                if (!BEHAVIOUR_BASE_CLASS.equals(lazyTick.getDeclaringClass().getName())) {
                    return Boolean.TRUE;
                }
                return Boolean.FALSE;
            } catch (Throwable ignored) {
                return Boolean.TRUE;
            }
        }
    };

    @Shadow(remap = false)
    private Map<?, ?> behaviours;
    @Shadow(remap = false)
    private boolean initialized;
    @Shadow(remap = false)
    protected int lazyTickCounter;

    @Unique
    private final boolean prts$isPumpBe = PUMP_BE_CLASS.equals(this.getClass().getName());
    @Unique
    private Object[] prts$activeBehaviours;
    @Unique
    private int prts$cachedBehaviourSize = -1;
    @Unique
    private boolean prts$onlyPassiveBehaviours;

    protected PrtsCreateSmartBlockEntityFastMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public boolean prts$isSmartInitialized() {
        return this.initialized;
    }

    @Override
    public boolean prts$hasOnlyPassiveBehaviours() {
        Map<?, ?> map = this.behaviours;
        if (map == null) {
            return false;
        }
        if (this.prts$activeBehaviours == null || this.prts$cachedBehaviourSize != map.size()) {
            this.prts$rebuildActiveBehaviours(map);
        }
        return this.prts$onlyPassiveBehaviours;
    }

    @Override
    public boolean prts$tryDecrementLazyTickCounter() {
        int current = this.lazyTickCounter;
        if (current <= 0) {
            return false;
        }
        this.lazyTickCounter = current - 1;
        return true;
    }

    @Inject(method = "initialize()V", at = @At("TAIL"), remap = false)
    private void prts$invalidateOnInitialize(CallbackInfo ci) {
        this.prts$cachedBehaviourSize = -1;
    }

    @Inject(
        method = "attachBehaviourLate(Lcom/simibubi/create/foundation/blockEntity/behaviour/BlockEntityBehaviour;)V",
        at = @At("TAIL"),
        remap = false)
    private void prts$invalidateOnAttach(@Coerce Object behaviour, CallbackInfo ci) {
        this.prts$cachedBehaviourSize = -1;
    }

    @Inject(
        method = "removeBehaviour(Lcom/simibubi/create/foundation/blockEntity/behaviour/BehaviourType;)V",
        at = @At("TAIL"),
        remap = false)
    private void prts$invalidateOnRemove(@Coerce Object type, CallbackInfo ci) {
        this.prts$cachedBehaviourSize = -1;
    }

    @Inject(
        method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At("TAIL"),
        remap = false)
    private void prts$invalidateOnRead(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        this.prts$cachedBehaviourSize = -1;
    }

    @SuppressWarnings("unchecked")
    @WrapOperation(
        method = "tick()V",
        at = @At(
            value = "INVOKE",
            target = "Lcom/simibubi/create/foundation/blockEntity/SmartBlockEntity;forEachBehaviour(Ljava/util/function/Consumer;)V"),
        remap = false)
    private void prts$tickOnlyActiveBehaviours(@Coerce Object self, Consumer<?> action, Operation<Void> original) {
        if (!KernelSettings.modParallelFast() || self != this || this.level == null || this.level.isClientSide) {
            original.call(self, action);
            return;
        }
        Map<?, ?> map = this.behaviours;
        if (map == null) {
            original.call(self, action);
            return;
        }
        Object[] active = this.prts$activeBehaviours;
        int mapSize = map.size();
        if (active == null || this.prts$cachedBehaviourSize != mapSize) {
            active = this.prts$rebuildActiveBehaviours(map);
        }
        int activeLen = active.length;
        if (activeLen == 0) {
            return;
        }
        // Preserve third-party idle pump fluid tick skipping when present.
        if (this.prts$isPumpBe || activeLen == mapSize) {
            original.call(self, action);
            return;
        }
        Consumer<Object> consumer = (Consumer<Object>) action;
        for (int i = 0; i < activeLen; i++) {
            consumer.accept(active[i]);
        }
    }

    @Unique
    private Object[] prts$rebuildActiveBehaviours(Map<?, ?> map) {
        int size = map.size();
        if (size == 0) {
            this.prts$onlyPassiveBehaviours = true;
            this.prts$cachedBehaviourSize = 0;
            this.prts$activeBehaviours = EMPTY_ACTIVE;
            return EMPTY_ACTIVE;
        }
        Object[] tmp = null;
        int count = 0;
        boolean passiveOnly = true;
        for (Object behaviour : map.values()) {
            if (behaviour == null) {
                passiveOnly = false;
                continue;
            }
            if (passiveOnly && !BRACKETED_BEHAVIOUR_CLASS.equals(behaviour.getClass().getName())) {
                passiveOnly = false;
            }
            if (PRTS_ACTIVE_BEHAVIOUR_CLASS.get(behaviour.getClass())) {
                if (tmp == null) {
                    tmp = new Object[size];
                }
                tmp[count++] = behaviour;
            }
        }
        Object[] result;
        if (count == 0) {
            result = EMPTY_ACTIVE;
        } else if (count == size) {
            result = tmp;
        } else {
            result = new Object[count];
            System.arraycopy(tmp, 0, result, 0, count);
        }
        this.prts$onlyPassiveBehaviours = passiveOnly;
        this.prts$cachedBehaviourSize = size;
        this.prts$activeBehaviours = result;
        return result;
    }
}
