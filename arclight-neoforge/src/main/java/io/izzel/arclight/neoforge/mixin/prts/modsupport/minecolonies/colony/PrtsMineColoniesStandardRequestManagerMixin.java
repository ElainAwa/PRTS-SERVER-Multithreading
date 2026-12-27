/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.Collection;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/** Serializes StandardRequestManager entrypoints per colony with a reentrant lock so distinct
 * colonies run in parallel while nested callbacks on the same thread re-enter without deadlocking. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.requestsystem.management.manager.StandardRequestManager", remap = false)
public abstract class PrtsMineColoniesStandardRequestManagerMixin implements PrtsModConcurrency.ColonyRequestLockBridge {

    @Unique
    private final ReentrantLock prts$requestLock = new ReentrantLock();

    @Override
    public ReentrantLock prts$colonyRequestLock() {
        return this.prts$requestLock;
    }

    @Coerce
    @WrapMethod(
        method = "createRequest(Lcom/minecolonies/api/colony/requestsystem/requester/IRequester;Lcom/minecolonies/api/colony/requestsystem/requestable/IRequestable;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
        remap = false)
    private Object prts$lockCreateRequest(@Coerce Object requester, @Coerce Object requestable,
                                          Operation<Object> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(requester, requestable);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "assignRequest(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)V",
        remap = false)
    private void prts$lockAssignRequest(@Coerce Object token, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(token);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "createAndAssignRequest(Lcom/minecolonies/api/colony/requestsystem/requester/IRequester;Lcom/minecolonies/api/colony/requestsystem/requestable/IRequestable;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
        remap = false)
    private Object prts$lockCreateAndAssign(@Coerce Object requester, @Coerce Object requestable,
                                            Operation<Object> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(requester, requestable);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "reassignRequest(Lcom/minecolonies/api/colony/requestsystem/token/IToken;Ljava/util/Collection;)Lcom/minecolonies/api/colony/requestsystem/token/IToken;",
        remap = false)
    private Object prts$lockReassignRequest(@Coerce Object token, Collection<Object> blacklist,
                                            Operation<Object> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(token, blacklist);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "getRequestForToken(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)Lcom/minecolonies/api/colony/requestsystem/request/IRequest;",
        remap = false)
    private Object prts$lockGetRequestForToken(@Coerce Object token, Operation<Object> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(token);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "getResolverForToken(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)Lcom/minecolonies/api/colony/requestsystem/resolver/IRequestResolver;",
        remap = false)
    private Object prts$lockGetResolverForToken(@Coerce Object token, Operation<Object> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(token);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @Coerce
    @WrapMethod(
        method = "getResolverForRequest(Lcom/minecolonies/api/colony/requestsystem/token/IToken;)Lcom/minecolonies/api/colony/requestsystem/resolver/IRequestResolver;",
        remap = false)
    private Object prts$lockGetResolverForRequest(@Coerce Object token, Operation<Object> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(token);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "updateRequestState(Lcom/minecolonies/api/colony/requestsystem/token/IToken;Lcom/minecolonies/api/colony/requestsystem/request/RequestState;)V",
        remap = false)
    private void prts$lockUpdateRequestState(@Coerce Object token, @Coerce Object state, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(token, state);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "onProviderAddedToColony(Lcom/minecolonies/api/colony/requestsystem/resolver/IRequestResolverProvider;)V",
        remap = false)
    private void prts$lockOnProviderAdded(@Coerce Object provider, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(provider);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "overruleRequest(Lcom/minecolonies/api/colony/requestsystem/token/IToken;Lnet/minecraft/world/item/ItemStack;)V",
        remap = false)
    private void prts$lockOverruleRequest(@Coerce Object token, ItemStack stack, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(token, stack);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "onProviderRemovedFromColony(Lcom/minecolonies/api/colony/requestsystem/resolver/IRequestResolverProvider;)V",
        remap = false)
    private void prts$lockOnProviderRemoved(@Coerce Object provider, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(provider);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "onRequesterRemovedFromColony(Lcom/minecolonies/api/colony/requestsystem/requester/IRequester;)V",
        remap = false)
    private void prts$lockOnRequesterRemoved(@Coerce Object requester, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(requester);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(method = "onColonyUpdate(Ljava/util/function/Predicate;)V", remap = false)
    private void prts$lockOnColonyUpdate(Predicate<Object> predicate, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(predicate);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(method = "reset()V", remap = false)
    private void prts$lockReset(Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call();
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "serializeNBT(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;",
        remap = false)
    private CompoundTag prts$lockSerializeNBT(HolderLookup.Provider provider, Operation<CompoundTag> original) {
        this.prts$requestLock.lock();
        try {
            return original.call(provider);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "deserializeNBT(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V",
        remap = false)
    private void prts$lockDeserializeNBT(HolderLookup.Provider provider, CompoundTag nbt, Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(provider, nbt);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "serialize(Lcom/minecolonies/api/colony/requestsystem/factory/IFactoryController;Lnet/minecraft/network/RegistryFriendlyByteBuf;)V",
        remap = false)
    private void prts$lockSerialize(@Coerce Object controller, RegistryFriendlyByteBuf buffer,
                                    Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(controller, buffer);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(
        method = "deserialize(Lcom/minecolonies/api/colony/requestsystem/factory/IFactoryController;Lnet/minecraft/network/RegistryFriendlyByteBuf;)V",
        remap = false)
    private void prts$lockDeserialize(@Coerce Object controller, RegistryFriendlyByteBuf buffer,
                                      Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call(controller, buffer);
        } finally {
            this.prts$requestLock.unlock();
        }
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$lockTick(Operation<Void> original) {
        this.prts$requestLock.lock();
        try {
            original.call();
        } finally {
            this.prts$requestLock.unlock();
        }
    }
}
