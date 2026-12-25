/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.item.ItemStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Replaces BrassTunnelBlockEntity's static scratch map and set inside distribute() with cleared
 * ThreadLocals so disjoint brass tunnel groups can execute concurrently without an L1 lane. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity", remap = false)
public abstract class PrtsCreateBrassTunnelConcurrentMixin {

    @Unique
    private static final ThreadLocal<Map<Object, ItemStack>> PRTS_DISTRIBUTED =
        ThreadLocal.withInitial(IdentityHashMap::new);

    @Unique
    private static final ThreadLocal<Set<Object>> PRTS_FULL =
        ThreadLocal.withInitial(HashSet::new);

    @WrapOperation(
        method = "distribute(Ljava/util/List;)V",
        at = @At(
            value = "FIELD",
            target = "Lcom/simibubi/create/content/logistics/tunnel/BrassTunnelBlockEntity;distributed:Ljava/util/Map;",
            opcode = Opcodes.GETSTATIC),
        remap = false)
    private Map<Object, ItemStack> prts$threadLocalDistributed(Operation<Map<Object, ItemStack>> original) {
        return PRTS_DISTRIBUTED.get();
    }

    @WrapOperation(
        method = "distribute(Ljava/util/List;)V",
        at = @At(
            value = "FIELD",
            target = "Lcom/simibubi/create/content/logistics/tunnel/BrassTunnelBlockEntity;full:Ljava/util/Set;",
            opcode = Opcodes.GETSTATIC),
        remap = false)
    private Set<Object> prts$threadLocalFull(Operation<Set<Object>> original) {
        return PRTS_FULL.get();
    }

    @WrapMethod(method = "distribute(Ljava/util/List;)V", remap = false)
    private void prts$clearScratchOnExit(List<Object> validTargets, Operation<Void> original) {
        try {
            original.call(validTargets);
        } finally {
            PRTS_DISTRIBUTED.get().clear();
            PRTS_FULL.get().clear();
        }
    }
}
