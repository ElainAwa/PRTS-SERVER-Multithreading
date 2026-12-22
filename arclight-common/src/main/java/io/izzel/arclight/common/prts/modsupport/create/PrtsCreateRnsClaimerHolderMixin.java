/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.create;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Synchronizes CreateRNS's static {@code DepositClaimerInstanceHolder.instances} registry under a
 * leaf lock and snapshots position sets before calling {@code Level.getBlockEntity} so parallel
 * kinetic workers can register, remove, and query deposit claimers without racing on fastutil
 * tables or holding locks across world lookups.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "create_rns", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.bmaster.createrns.content.deposit.claiming.DepositClaimerInstanceHolder", remap = false)
public abstract class PrtsCreateRnsClaimerHolderMixin {

    @Shadow
    private static Object2ObjectOpenHashMap<Object, ObjectOpenHashSet<BlockPos>> instances;

    @Unique
    private static final Object PRTS_CLAIMER_LOCK = new Object();

    @Unique
    private static volatile Class<?> prts$claimerHolderType;

    @Unique
    private static volatile MethodHandle prts$getClaimerHandle;

    @Unique
    private static volatile boolean prts$claimerApiResolved;

    @WrapMethod(method = "addClaimer", remap = false)
    private static void prts$syncAddClaimer(@Coerce Object claimer, Operation<Void> original) {
        synchronized (PRTS_CLAIMER_LOCK) {
            original.call(claimer);
        }
    }

    @WrapMethod(method = "removeClaimer", remap = false)
    private static void prts$syncRemoveClaimer(@Coerce Object claimer, Operation<Void> original) {
        synchronized (PRTS_CLAIMER_LOCK) {
            original.call(claimer);
        }
    }

    @WrapMethod(method = "clear", remap = false)
    private static void prts$syncClear(Operation<Void> original) {
        synchronized (PRTS_CLAIMER_LOCK) {
            original.call();
        }
    }

    @WrapMethod(
        method = "getClaimers(Lnet/minecraft/world/level/Level;Lcom/bmaster/createrns/content/deposit/operating/sublevel/OperatingSublevelAdapter$SidedOperatingSublevel;)Lit/unimi/dsi/fastutil/objects/ObjectOpenHashSet;",
        remap = false)
    private static ObjectOpenHashSet<Object> prts$snapshotGetClaimersForSublevel(
            Level level, @Coerce Object sublevel, Operation<ObjectOpenHashSet<Object>> original) {
        ObjectOpenHashSet<Object> collected = prts$collectClaimersForSublevel(level, sublevel);
        if (collected != null) {
            return collected;
        }
        synchronized (PRTS_CLAIMER_LOCK) {
            return original.call(level, sublevel);
        }
    }

    @WrapMethod(
        method = "getClaimers(Lnet/minecraft/world/level/Level;)Lit/unimi/dsi/fastutil/objects/ObjectOpenHashSet;",
        remap = false)
    private static ObjectOpenHashSet<Object> prts$snapshotGetClaimers(
            Level level, Operation<ObjectOpenHashSet<Object>> original) {
        if (!prts$ensureClaimerApi()) {
            synchronized (PRTS_CLAIMER_LOCK) {
                return original.call(level);
            }
        }
        Object[] sublevels;
        synchronized (PRTS_CLAIMER_LOCK) {
            if (instances.isEmpty()) {
                return new ObjectOpenHashSet<>();
            }
            sublevels = instances.keySet().toArray();
        }
        ObjectOpenHashSet<Object> result = new ObjectOpenHashSet<>();
        for (Object sublevel : sublevels) {
            ObjectOpenHashSet<Object> part = prts$collectClaimersForSublevel(level, sublevel);
            if (part == null) {
                synchronized (PRTS_CLAIMER_LOCK) {
                    return original.call(level);
                }
            }
            result.addAll(part);
        }
        return result;
    }

    @Unique
    private static ObjectOpenHashSet<Object> prts$collectClaimersForSublevel(Level level, Object sublevel) {
        if (!prts$ensureClaimerApi()) {
            return null;
        }
        BlockPos[] snapshot;
        synchronized (PRTS_CLAIMER_LOCK) {
            ObjectOpenHashSet<BlockPos> positions = instances.get(sublevel);
            if (positions == null || positions.isEmpty()) {
                return new ObjectOpenHashSet<>();
            }
            snapshot = positions.toArray(new BlockPos[0]);
        }
        Class<?> holderType = prts$claimerHolderType;
        MethodHandle getClaimer = prts$getClaimerHandle;
        ObjectOpenHashSet<Object> result = new ObjectOpenHashSet<>();
        List<BlockPos> stale = null;
        for (BlockPos pos : snapshot) {
            BlockEntity be = level.getBlockEntity(pos);
            if (holderType.isInstance(be)) {
                try {
                    result.add(getClaimer.invoke(be));
                } catch (Throwable ignored) {
                    return null;
                }
            } else {
                if (stale == null) {
                    stale = new ArrayList<>();
                }
                stale.add(pos);
            }
        }
        if (stale != null) {
            synchronized (PRTS_CLAIMER_LOCK) {
                ObjectOpenHashSet<BlockPos> positions = instances.get(sublevel);
                if (positions != null) {
                    for (BlockPos pos : stale) {
                        positions.remove(pos);
                    }
                    if (positions.isEmpty()) {
                        instances.remove(sublevel);
                    }
                }
            }
        }
        return result;
    }

    @Unique
    private static boolean prts$ensureClaimerApi() {
        if (prts$claimerApiResolved) {
            return prts$claimerHolderType != null && prts$getClaimerHandle != null;
        }
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Class<?> type = Class.forName(
                "com.bmaster.createrns.content.deposit.claiming.IClaimerHolderBE",
                false, lookup.lookupClass().getClassLoader());
            Method method = type.getMethod("getClaimer");
            prts$claimerHolderType = type;
            prts$getClaimerHandle = lookup.unreflect(method);
        } catch (Throwable ignored) {
            prts$claimerHolderType = null;
            prts$getClaimerHandle = null;
        } finally {
            prts$claimerApiResolved = true;
        }
        return prts$claimerHolderType != null && prts$getClaimerHandle != null;
    }
}
