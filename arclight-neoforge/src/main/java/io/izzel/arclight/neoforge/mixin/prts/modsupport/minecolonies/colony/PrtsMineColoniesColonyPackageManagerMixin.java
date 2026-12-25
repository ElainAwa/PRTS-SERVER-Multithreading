/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.server.level.ServerPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces ColonyPackageManager's HashSet subscriber sets with concurrent key sets and preserves
 * thread safety when updateColonyViews() resets newSubscribers. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.managers.ColonyPackageManager", remap = false)
public abstract class PrtsMineColoniesColonyPackageManagerMixin {

    @Shadow(remap = false)
    private Set<ServerPlayer> closeSubscribers;

    @Shadow(remap = false)
    private Set<ServerPlayer> importantColonyPlayers;

    @Shadow(remap = false)
    private Set<ServerPlayer> newSubscribers;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentSubscriberSets(CallbackInfo ci) {
        this.closeSubscribers = prts$toConcurrentSet(this.closeSubscribers);
        this.importantColonyPlayers = prts$toConcurrentSet(this.importantColonyPlayers);
        this.newSubscribers = prts$toConcurrentSet(this.newSubscribers);
    }

    @WrapOperation(
        method = "updateColonyViews()V",
        at = @At(
            value = "FIELD",
            target = "Lcom/minecolonies/core/colony/managers/ColonyPackageManager;newSubscribers:Ljava/util/Set;",
            opcode = Opcodes.PUTFIELD),
        remap = false)
    private void prts$keepConcurrentNewSubscribers(@Coerce Object self,
                                                   Set<ServerPlayer> nextSet,
                                                   Operation<Void> original) {
        original.call(self, prts$toConcurrentSet(nextSet));
    }

    @Unique
    private static Set<ServerPlayer> prts$toConcurrentSet(Set<ServerPlayer> source) {
        if (source instanceof ConcurrentHashMap.KeySetView<?, ?>) {
            return source;
        }
        Set<ServerPlayer> concurrent = ConcurrentHashMap.newKeySet();
        if (source != null && !source.isEmpty()) {
            concurrent.addAll(source);
        }
        return concurrent;
    }
}
