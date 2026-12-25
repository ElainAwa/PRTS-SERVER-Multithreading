/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Synchronizes Ponder/Catnip WorldAttached per-world WeakHashMap and global registry list so
 * concurrent world ticks and parallel BE islands never corrupt WeakHashMap buckets. */
@LoadIfMod(modid = "ponder", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.createmod.catnip.data.WorldAttached", remap = false)
public abstract class PrtsPonderWorldAttachedMixin<T> {

    @Shadow(remap = false)
    static List<WeakReference<Map<LevelAccessor, ?>>> allMaps;

    @Shadow(remap = false)
    @Final
    @Mutable
    private Map<LevelAccessor, T> attached;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$syncAllMaps(CallbackInfo ci) {
        allMaps = Collections.synchronizedList(new ArrayList<>());
    }

    @Inject(
        method = "<init>",
        at = @At(value = "FIELD", target = "Lnet/createmod/catnip/data/WorldAttached;attached:Ljava/util/Map;",
            opcode = org.objectweb.asm.Opcodes.PUTFIELD, shift = At.Shift.AFTER),
        remap = false)
    private void prts$wrapAttachedSynchronized(CallbackInfo ci) {
        this.attached = Collections.synchronizedMap(new WeakHashMap<>());
    }

    @WrapMethod(method = "invalidateWorld(Lnet/minecraft/world/level/LevelAccessor;)V", remap = false)
    private static void prts$syncInvalidateWorld(LevelAccessor world, Operation<Void> original) {
        synchronized (allMaps) {
            original.call(world);
        }
    }
}
