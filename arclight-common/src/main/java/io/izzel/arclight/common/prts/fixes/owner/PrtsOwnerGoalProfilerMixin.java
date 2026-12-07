/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityAdmissionPolicy;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.function.Supplier;

/** Uses inactive profiler in parallel owner bodies and tracks non-vanilla Goal registrations. */
@Mixin(GoalSelector.class)
public abstract class PrtsOwnerGoalProfilerMixin implements EntityAdmissionPolicy.ForeignGoalAccess {

    @Shadow
    @Final
    private Set<WrappedGoal> availableGoals;

    @Unique
    private volatile boolean prts$hasNonVanillaGoal;

    @WrapOperation(method = {"tick", "tickRunningGoals"},
        at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"))
    private Object prts$ownerGoalProfiler(Supplier<?> supplier, Operation<Object> original) {
        return OwnerBodyMarker.active() ? InactiveProfiler.INSTANCE : original.call(supplier);
    }

    @Inject(method = "addGoal", at = @At("HEAD"))
    private void prts$trackModGoalOnAdd(int priority, Goal goal, CallbackInfo ci) {
        if (goal != null && !EntityAdmissionPolicy.isCoreVanillaAiClass(goal.getClass())) {
            this.prts$hasNonVanillaGoal = true;
        }
    }

    @Inject(method = {"removeGoal", "removeAllGoals"}, at = @At("TAIL"))
    private void prts$recheckModGoalsOnRemove(CallbackInfo ci) {
        if (!this.prts$hasNonVanillaGoal) {
            return;
        }
        boolean found = false;
        for (WrappedGoal wrapped : this.availableGoals) {
            Goal goal = wrapped.getGoal();
            if (goal != null && !EntityAdmissionPolicy.isCoreVanillaAiClass(goal.getClass())) {
                found = true;
                break;
            }
        }
        this.prts$hasNonVanillaGoal = found;
    }

    @Override
    public boolean prts$hasUntrustedForeignGoal() {
        if (!this.prts$hasNonVanillaGoal) {
            return false;
        }
        for (WrappedGoal wrapped : this.availableGoals) {
            Goal goal = wrapped.getGoal();
            if (goal != null && !EntityAdmissionPolicy.isTrustedAiClass(goal.getClass())) {
                return true;
            }
        }
        return false;
    }
}
