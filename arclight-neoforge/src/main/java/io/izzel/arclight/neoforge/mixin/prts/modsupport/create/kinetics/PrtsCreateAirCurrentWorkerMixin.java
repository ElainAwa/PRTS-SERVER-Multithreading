/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.ArrayList;
import java.util.List;

/** Enables EncasedFan AirCurrent rebuilds and empty-entity checks on spatial BE workers while
 * deferring non-empty entity pushing/processing to the host thread. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.fan.AirCurrent", remap = false)
public abstract class PrtsCreateAirCurrentWorkerMixin {

    @Shadow(remap = false)
    protected List<Entity> caughtEntities;

    @WrapOperation(
        method = "findEntities()V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
        remap = false)
    private List<Entity> prts$findEntitiesOnWorker(Level level, Entity except, AABB area,
                                                   Operation<List<Entity>> original) {
        if (ModWaveScope.active() && level instanceof ServerLevel serverLevel && area != null) {
            List<Entity> found = MacroRegionEntitySlice.queryEntities(serverLevel, area);
            if (found.isEmpty()) {
                return new ArrayList<>(0);
            }
            ArrayList<Entity> filtered = new ArrayList<>(found.size());
            for (int i = 0, n = found.size(); i < n; i++) {
                Entity e = found.get(i);
                if (e != except && !e.isSpectator()) {
                    filtered.add(e);
                }
            }
            return filtered;
        }
        return original.call(level, except, area);
    }

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/fan/AirCurrent;tickAffectedEntities(Lnet/minecraft/world/level/Level;)V"),
        remap = false)
    private void prts$deferNonEmptyAffectedEntities(@Coerce Object self, Level level, Operation<Void> original) {
        if (!ModWaveScope.active() || level == null || level.isClientSide) {
            original.call(self, level);
            return;
        }
        List<Entity> caught = this.caughtEntities;
        if (caught == null || caught.isEmpty()) {
            return;
        }
        if (!ModWaveScope.deferOnActiveWorkerScope(() -> original.call(self, level))) {
            original.call(self, level);
        }
    }
}
