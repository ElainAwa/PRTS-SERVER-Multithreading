/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Collection;
import java.util.concurrent.locks.ReentrantLock;

/** Acquires the parent StandardRequestManager per-colony reentrant lock on direct RequestHandler
 * entrypoints so callers bypassing StandardRequestManager cannot iterate or mutate request BiMaps
 * concurrently with another worker thread. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.requestsystem.management.handlers.RequestHandler", remap = false)
public abstract class PrtsMineColoniesRequestHandlerMixin {

    @Unique
    private static volatile MethodHandle prts$managerGetter;

    @Unique
    private ReentrantLock prts$lock() {
        Object mgr = prts$readManager(this);
        return mgr instanceof PrtsModConcurrency.ColonyRequestLockBridge bridge
            ? bridge.prts$colonyRequestLock()
            : null;
    }

    @Unique
    private static Object prts$readManager(Object self) {
        MethodHandle getter = prts$managerGetter;
        if (getter == null) {
            try {
                Field f = self.getClass().getDeclaredField("manager");
                f.setAccessible(true);
                getter = MethodHandles.lookup().unreflectGetter(f)
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$managerGetter = getter;
            } catch (Throwable ignored) {
                return null;
            }
        }
        try {
            return getter.invokeExact(self);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Coerce
    @WrapMethod(
        method = "createRequest(Lcom/minecolonies/api/colony/requestsystem/requester/IRequester;Lcom/minecolonies/api/colony/requestsystem/requestable/IRequestable;)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockCreateRequest(@Coerce Object requester, @Coerce Object requestable,
                                          Operation<Object> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(requester, requestable);
        }
        lock.lock();
        try {
            return original.call(requester, requestable);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "registerRequest(Lcom/minecolonies/api/colony/requestsystem/request/IRequest;)V",
        remap = false)
    private void prts$lockRegisterRequest(@Coerce Object request, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(request);
            return;
        }
        lock.lock();
        try {
            original.call(request);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "assignRequest(Lcom/minecolonies/api/colony/requestsystem/request/IRequest;)V",
        remap = false)
    private void prts$lockAssignRequest(@Coerce Object request, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(request);
            return;
        }
        lock.lock();
        try {
            original.call(request);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "assignRequest(Lcom/minecolonies/api/colony/requestsystem/request/IRequest;Ljava/util/Collection;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
        remap = false)
    private Object prts$lockAssignRequestWithBlacklist(@Coerce Object request, Collection<Object> blacklist,
                                                       Operation<Object> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(request, blacklist);
        }
        lock.lock();
        try {
            return original.call(request, blacklist);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "assignRequestDefault(Lcom/minecolonies/api/colony/requestsystem/request/IRequest;Ljava/util/Collection;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
        remap = false)
    private Object prts$lockAssignRequestDefault(@Coerce Object request, Collection<Object> blacklist,
                                                 Operation<Object> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(request, blacklist);
        }
        lock.lock();
        try {
            return original.call(request, blacklist);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "reassignRequest(Lcom/minecolonies/api/colony/requestsystem/request/IRequest;Ljava/util/Collection;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
        remap = false)
    private Object prts$lockReassignRequest(@Coerce Object request, Collection<Object> blacklist,
                                            Operation<Object> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(request, blacklist);
        }
        lock.lock();
        try {
            return original.call(request, blacklist);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "isAssigned(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)Z",
        remap = false)
    private boolean prts$lockIsAssigned(@Coerce Object token, Operation<Boolean> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(token);
        }
        lock.lock();
        try {
            return original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "onRequestResolved(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockOnRequestResolved(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "onRequestCompleted(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockOnRequestCompleted(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "onRequestOverruled(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockOnRequestOverruled(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "onRequestCancelled(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockOnRequestCancelled(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "onChildRequestCancelled(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockOnChildRequestCancelled(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "onRequestCancelledDirectly(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockOnRequestCancelledDirectly(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "cleanRequestData(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockCleanRequestData(@Coerce Object token, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(token);
            return;
        }
        lock.lock();
        try {
            original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "removeRequester(Lcom/minecolonies/api/colony/requestsystem/requester/IRequester;)V",
        remap = false)
    private void prts$lockRemoveRequester(@Coerce Object requester, Operation<Void> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            original.call(requester);
            return;
        }
        lock.lock();
        try {
            original.call(requester);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "getRequest(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockGetRequest(@Coerce Object token, Operation<Object> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(token);
        }
        lock.lock();
        try {
            return original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "getRequestOrNull(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockGetRequestOrNull(@Coerce Object token, Operation<Object> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(token);
        }
        lock.lock();
        try {
            return original.call(token);
        } finally {
            lock.unlock();
        }
    }

    @WrapMethod(
        method = "getRequestsMadeByRequester(Lcom/minecolonies/api/colony/requestsystem/requester/IRequester;)Ljava/util/Collection;",
        remap = false)
    private Collection<Object> prts$lockGetRequestsMadeByRequester(@Coerce Object requester,
                                                                   Operation<Collection<Object>> original) {
        ReentrantLock lock = prts$lock();
        if (lock == null) {
            return original.call(requester);
        }
        lock.lock();
        try {
            return original.call(requester);
        } finally {
            lock.unlock();
        }
    }
}
