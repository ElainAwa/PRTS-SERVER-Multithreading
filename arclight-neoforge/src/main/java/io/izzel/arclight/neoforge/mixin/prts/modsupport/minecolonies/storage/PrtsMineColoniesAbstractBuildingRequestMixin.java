/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.google.common.reflect.TypeToken;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.Map;

/** Synchronizes AbstractBuilding request-map mutations under the building data store leaf lock
 * while releasing the lock before invoking RequestManager, CitizenManager, or markDirty callbacks. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.buildings.AbstractBuilding", remap = false)
public abstract class PrtsMineColoniesAbstractBuildingRequestMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$citizenGetId;
    @Unique
    private static volatile MethodHandle prts$requestGetId;
    @Unique
    private static volatile MethodHandle prts$requestGetRequest;
    @Unique
    private static volatile MethodHandle prts$buildingGetColony;
    @Unique
    private static volatile MethodHandle prts$colonyGetRequestManager;
    @Unique
    private static volatile MethodHandle prts$colonyGetCitizenManager;
    @Unique
    private static volatile MethodHandle prts$reqMgrUpdateState;
    @Unique
    private static volatile MethodHandle prts$citizenMgrGetCivilian;
    @Unique
    private static volatile MethodHandle prts$citizenOnCompleted;
    @Unique
    private static volatile MethodHandle prts$citizenOnCancelled;
    @Unique
    private static volatile Object prts$stateReceived;

    @Shadow(remap = false)
    public abstract Map<Object, Collection<Object>> getOpenRequestsByRequestableType();

    @Shadow(remap = false)
    protected abstract Map<Integer, Collection<Object>> getOpenRequestsByCitizen();

    @Shadow(remap = false)
    private Map<Integer, Collection<Object>> getCompletedRequestsByCitizen() {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private Map<Object, Integer> getCitizensByRequest() {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    public abstract void markDirty();

    @WrapMethod(
        method = "addRequestToMaps(ILcom/minecolonies/api/colony/requestsystem/token/IToken;Lcom/google/common/reflect/TypeToken;)V",
        remap = false
    )
    private void prts$atomicAddRequestToMaps(
        int citizenId, @Coerce Object requestToken, TypeToken<?> requested, Operation<Void> original) {
        Map<Object, Collection<Object>> byType = this.getOpenRequestsByRequestableType();
        Object leafLock = prts$resolveLeafLock(byType);
        PrtsModConcurrency.addBuildingRequest(
            leafLock,
            byType,
            this.getOpenRequestsByCitizen(),
            this.getCitizensByRequest(),
            citizenId,
            requestToken,
            requested
        );
    }

    @WrapMethod(
        method = "markRequestAsAccepted(Lcom/minecolonies/api/colony/ICitizenData;Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false
    )
    private void prts$atomicMarkRequestAsAccepted(
        @Coerce Object citizenData, @Coerce Object token, Operation<Void> original) {
        prts$ensureHandles(this.getClass());
        if (!prts$handlesReady()) {
            original.call(citizenData, token);
            return;
        }
        int citizenId;
        try {
            citizenId = (int) prts$citizenGetId.invokeExact(citizenData);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        Object leafLock = prts$resolveLeafLock(this.getOpenRequestsByRequestableType());
        if (!PrtsModConcurrency.acceptCompletedBuildingRequest(
            leafLock, this.getCompletedRequestsByCitizen(), citizenId, token)) {
            throw new IllegalArgumentException(
                "The given token " + token + " is not known as a completed request waiting for acceptance by the citizen.");
        }
        try {
            Object colony = prts$buildingGetColony.invokeExact((Object) this);
            Object reqMgr = prts$colonyGetRequestManager.invokeExact(colony);
            prts$reqMgrUpdateState.invokeExact(reqMgr, token, prts$stateReceived);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        this.markDirty();
    }

    @WrapMethod(
        method = "onRequestedRequestComplete(Lcom/minecolonies/api/colony/requestsystem/manager/IRequestManager;Lcom/minecolonies/api/colony/requestsystem/request/IRequest;)V",
        remap = false
    )
    private void prts$atomicOnRequestedRequestComplete(
        @Coerce Object manager, @Coerce Object request, Operation<Void> original) {
        prts$ensureHandles(this.getClass());
        if (!prts$handlesReady()) {
            original.call(manager, request);
            return;
        }
        Object token;
        Object reqObj;
        try {
            token = prts$requestGetId.invokeExact(request);
            reqObj = prts$requestGetRequest.invokeExact(request);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        Object reqType = reqObj != null ? TypeToken.of(reqObj.getClass()) : null;
        Map<Object, Collection<Object>> byType = this.getOpenRequestsByRequestableType();
        Object leafLock = prts$resolveLeafLock(byType);
        Integer citizenId = PrtsModConcurrency.completeBuildingRequest(
            leafLock,
            byType,
            this.getOpenRequestsByCitizen(),
            this.getCompletedRequestsByCitizen(),
            this.getCitizensByRequest(),
            token,
            reqType
        );
        // Invoke original outside leafLock so HEAD hooks (e.g. postbox completion listeners) still
        // fire; the vanilla body returns immediately because citizensByRequest no longer holds token.
        original.call(manager, request);
        if (citizenId == null) {
            return;
        }
        try {
            Object colony = prts$buildingGetColony.invokeExact((Object) this);
            if (citizenId < 0) {
                Object reqMgr = prts$colonyGetRequestManager.invokeExact(colony);
                prts$reqMgrUpdateState.invokeExact(reqMgr, token, prts$stateReceived);
            }
            Object citizenMgr = prts$colonyGetCitizenManager.invokeExact(colony);
            Object civilian = prts$citizenMgrGetCivilian.invokeExact(citizenMgr, citizenId.intValue());
            if (civilian != null) {
                prts$citizenOnCompleted.invokeExact(civilian, token);
            }
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        this.markDirty();
    }

    @WrapMethod(
        method = "onRequestedRequestCancelled(Lcom/minecolonies/api/colony/requestsystem/manager/IRequestManager;Lcom/minecolonies/api/colony/requestsystem/request/IRequest;)V",
        remap = false
    )
    private void prts$atomicOnRequestedRequestCancelled(
        @Coerce Object manager, @Coerce Object request, Operation<Void> original) {
        prts$ensureHandles(this.getClass());
        if (!prts$handlesReady()) {
            original.call(manager, request);
            return;
        }
        Object token;
        Object reqObj;
        try {
            token = prts$requestGetId.invokeExact(request);
            reqObj = prts$requestGetRequest.invokeExact(request);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        Object reqType = reqObj != null ? TypeToken.of(reqObj.getClass()) : null;
        Map<Object, Collection<Object>> byType = this.getOpenRequestsByRequestableType();
        Object leafLock = prts$resolveLeafLock(byType);
        Integer citizenId = PrtsModConcurrency.cancelBuildingRequest(
            leafLock,
            byType,
            this.getOpenRequestsByCitizen(),
            this.getCitizensByRequest(),
            token,
            reqType
        );
        if (citizenId == null) {
            return;
        }
        try {
            Object colony = prts$buildingGetColony.invokeExact((Object) this);
            Object citizenMgr = prts$colonyGetCitizenManager.invokeExact(colony);
            Object civilian = prts$citizenMgrGetCivilian.invokeExact(citizenMgr, citizenId.intValue());
            if (civilian != null) {
                prts$citizenOnCancelled.invokeExact(civilian, token);
            }
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
        this.markDirty();
    }

    @Unique
    private Object prts$resolveLeafLock(Map<Object, Collection<Object>> byType) {
        return byType instanceof PrtsModConcurrency.LeafLockHolder holder ? holder.prts$leafLock() : this;
    }

    @Unique
    private static boolean prts$handlesReady() {
        return prts$citizenGetId != null
            && prts$requestGetId != null
            && prts$requestGetRequest != null
            && prts$buildingGetColony != null
            && prts$colonyGetRequestManager != null
            && prts$colonyGetCitizenManager != null
            && prts$reqMgrUpdateState != null
            && prts$citizenMgrGetCivilian != null
            && prts$citizenOnCompleted != null
            && prts$citizenOnCancelled != null
            && prts$stateReceived != null;
    }

    @Unique
    private static void prts$ensureHandles(Class<?> buildingClass) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                ClassLoader loader = buildingClass.getClassLoader();
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> citizenClass = Class.forName("com.minecolonies.api.colony.ICitizenData", false, loader);
                Class<?> requestClass = Class.forName(
                    "com.minecolonies.api.colony.requestsystem.request.IRequest", false, loader);
                Class<?> tokenClass = Class.forName(
                    "com.minecolonies.api.colony.requestsystem.token.IToken", false, loader);
                Class<?> commonBuildingClass = Class.forName(
                    "com.minecolonies.api.colony.buildings.ICommonBuilding", false, loader);
                Class<?> colonyClass = Class.forName("com.minecolonies.api.colony.IColony", false, loader);
                Class<?> reqMgrClass = Class.forName(
                    "com.minecolonies.api.colony.requestsystem.manager.IRequestManager", false, loader);
                Class<?> citizenMgrClass = Class.forName(
                    "com.minecolonies.api.colony.managers.interfaces.ICitizenManager", false, loader);
                Class<?> stateClass = Class.forName(
                    "com.minecolonies.api.colony.requestsystem.request.RequestState", false, loader);

                prts$citizenGetId = lookup.unreflect(citizenClass.getMethod("getId"))
                    .asType(MethodType.methodType(int.class, Object.class));
                prts$requestGetId = lookup.unreflect(requestClass.getMethod("getId"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$requestGetRequest = lookup.unreflect(requestClass.getMethod("getRequest"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$buildingGetColony = lookup.unreflect(commonBuildingClass.getMethod("getColony"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$colonyGetRequestManager = lookup.unreflect(colonyClass.getMethod("getRequestManager"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$colonyGetCitizenManager = lookup.unreflect(colonyClass.getMethod("getCitizenManager"))
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$reqMgrUpdateState = lookup.unreflect(
                        reqMgrClass.getMethod("updateRequestState", tokenClass, stateClass))
                    .asType(MethodType.methodType(void.class, Object.class, Object.class, Object.class));
                prts$citizenMgrGetCivilian = lookup.unreflect(citizenMgrClass.getMethod("getCivilian", int.class))
                    .asType(MethodType.methodType(Object.class, Object.class, int.class));
                prts$citizenOnCompleted = lookup.unreflect(citizenClass.getMethod("onRequestCompleted", tokenClass))
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
                prts$citizenOnCancelled = lookup.unreflect(citizenClass.getMethod("onRequestCancelled", tokenClass))
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));
                prts$stateReceived = stateClass.getField("RECEIVED").get(null);
            } catch (Throwable ignored) {
                prts$stateReceived = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
