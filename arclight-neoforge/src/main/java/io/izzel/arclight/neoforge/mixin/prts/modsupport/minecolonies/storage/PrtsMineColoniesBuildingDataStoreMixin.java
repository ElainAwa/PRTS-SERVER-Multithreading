/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.Map;

/** Backs StandardRequestSystemBuildingDataStore tables with concurrent CopyOnWrite-valued maps
 * and a dedicated leaf lock so moveToSyncCitizen updates maps atomically without holding the lock
 * across job/request-manager callbacks. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.requestsystem.data.StandardRequestSystemBuildingDataStore", remap = false)
public abstract class PrtsMineColoniesBuildingDataStoreMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$citizenGetId;
    @Unique
    private static volatile MethodHandle prts$citizenGetJob;
    @Unique
    private static volatile MethodHandle prts$requestGetId;
    @Unique
    private static volatile MethodHandle prts$jobMarkRequestSync;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Object, Collection<Object>> openRequestsByRequestableType;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Int2ObjectMap<Collection<Object>> openRequestsByCitizen;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Int2ObjectMap<Collection<Object>> completedRequestsByCitizen;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Object2IntMap<Object> citizenByOpenRequest;

    @Unique
    private final Object prts$leafLock = new Object();

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentBuildingRequestMaps(CallbackInfo ci) {
        this.openRequestsByRequestableType = PrtsModConcurrency.newConcurrentCollectionMap(
            this.openRequestsByRequestableType, this.prts$leafLock);
        this.openRequestsByCitizen = PrtsModConcurrency.newConcurrentInt2ObjectCollectionMap(
            this.openRequestsByCitizen);
        this.completedRequestsByCitizen = PrtsModConcurrency.newConcurrentInt2ObjectCollectionMap(
            this.completedRequestsByCitizen);
        this.citizenByOpenRequest = PrtsModConcurrency.newCopyOnWriteObject2IntMap(
            this.citizenByOpenRequest);
    }

    @WrapMethod(
        method = "moveToSyncCitizen(Lcom/minecolonies/api/colony/ICitizenData;Lcom/minecolonies/api/colony/requestsystem/request/IRequest;)V",
        remap = false
    )
    private void prts$atomicMoveToSyncCitizen(
        @Coerce Object citizenData, @Coerce Object request, Operation<Void> original) {
        prts$ensureHandles(this.getClass());
        MethodHandle getCitizenId = prts$citizenGetId;
        MethodHandle getJob = prts$citizenGetJob;
        MethodHandle getReqId = prts$requestGetId;
        MethodHandle markSync = prts$jobMarkRequestSync;
        if (getCitizenId == null || getJob == null || getReqId == null || markSync == null) {
            original.call(citizenData, request);
            return;
        }
        int citizenId;
        Object token;
        try {
            citizenId = (int) getCitizenId.invokeExact(citizenData);
            token = getReqId.invokeExact(request);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        PrtsModConcurrency.moveBuildingRequestToCitizen(
            this.prts$leafLock,
            this.openRequestsByCitizen,
            this.completedRequestsByCitizen,
            this.citizenByOpenRequest,
            citizenId,
            token
        );
        try {
            Object job = getJob.invokeExact(citizenData);
            if (job != null) {
                markSync.invokeExact(job, token);
            }
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
    }

    @Unique
    private static void prts$ensureHandles(Class<?> ownerClass) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                ClassLoader loader = ownerClass.getClassLoader();
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> citizenClass = Class.forName("com.minecolonies.api.colony.ICitizenData", false, loader);
                Class<?> requestClass = Class.forName(
                    "com.minecolonies.api.colony.requestsystem.request.IRequest", false, loader);
                Class<?> jobClass = Class.forName("com.minecolonies.api.colony.jobs.IJob", false, loader);
                Class<?> tokenClass = Class.forName(
                    "com.minecolonies.api.colony.requestsystem.token.IToken", false, loader);

                prts$citizenGetId = lookup.unreflect(citizenClass.getMethod("getId"))
                    .asType(MethodType.methodType(int.class, Object.class));
                prts$citizenGetJob = lookup.unreflect(citizenClass.getMethod("getJob"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$requestGetId = lookup.unreflect(requestClass.getMethod("getId"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$jobMarkRequestSync = lookup.unreflect(jobClass.getMethod("markRequestSync", tokenClass))
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
            } catch (Throwable ignored) {
                prts$citizenGetId = null;
                prts$citizenGetJob = null;
                prts$requestGetId = null;
                prts$jobMarkRequestSync = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
