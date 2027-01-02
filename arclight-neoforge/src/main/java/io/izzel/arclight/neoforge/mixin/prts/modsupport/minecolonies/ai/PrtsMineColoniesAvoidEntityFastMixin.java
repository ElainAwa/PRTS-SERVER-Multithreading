/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;

/** Replaces EntityAICitizenAvoidEntity's unfiltered line-of-sight raycast over all nearby entities
 * with a zero-allocation MacroRegionEntitySlice lookup that checks targetEntityClass before LOS. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.ai.minimal.EntityAICitizenAvoidEntity", remap = false)
public abstract class PrtsMineColoniesAvoidEntityFastMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$handleResolved;
    @Unique
    private static volatile MethodHandle prts$citizenGetter;

    @Final
    @Shadow(remap = false)
    private float distanceFromEntity;

    @Final
    @Shadow(remap = false)
    private Class<? extends Entity> targetEntityClass;

    @WrapMethod(method = "getClosestToAvoid()Lnet/minecraft/world/entity/Entity;", remap = false)
    private Entity prts$sliceAvoidTargetFast(Operation<Entity> original) {
        if (!KernelSettings.modParallelFast() || this.targetEntityClass == null || this.targetEntityClass == Player.class) {
            return original.call();
        }
        Mob mob = prts$getCitizenMob();
        if (mob == null || !(mob.level() instanceof ServerLevel sl)) {
            return original.call();
        }
        AABB box = mob.getBoundingBox().inflate((double) this.distanceFromEntity, 3.0D, (double) this.distanceFromEntity);
        return MacroRegionEntitySlice.findFirstVisibleOfClass(sl, mob, box, this.targetEntityClass);
    }

    @Unique
    private Mob prts$getCitizenMob() {
        prts$ensureHandle(((Object) this).getClass());
        MethodHandle getter = prts$citizenGetter;
        if (getter == null) {
            return null;
        }
        try {
            Object raw = getter.invoke((Object) this);
            return raw instanceof Mob m ? m : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Unique
    private static void prts$ensureHandle(Class<?> ownerClass) {
        if (prts$handleResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handleResolved) {
                return;
            }
            try {
                Field f = ownerClass.getDeclaredField("citizen");
                f.setAccessible(true);
                prts$citizenGetter = MethodHandles.lookup().unreflectGetter(f);
            } catch (Throwable ignored) {
                prts$citizenGetter = null;
            } finally {
                prts$handleResolved = true;
            }
        }
    }
}
