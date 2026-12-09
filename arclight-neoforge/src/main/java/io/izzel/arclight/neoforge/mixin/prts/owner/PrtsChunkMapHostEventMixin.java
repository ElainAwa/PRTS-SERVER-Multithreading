/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Routes NeoForge ChunkEvent.Unload and ChunkDataEvent.Save to the primary server thread when
 * ChunkMap runs on a world worker, preserving mod thread-affinity at both post sites.
 * Primary-thread calls run inline; listener exceptions propagate unchanged. */
@Mixin(ChunkMap.class)
public abstract class PrtsChunkMapHostEventMixin {

    @Shadow
    @Final
    ServerLevel level;

    @WrapOperation(
        method = {"lambda$scheduleUnload$12", "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z"},
        at = @At(value = "INVOKE",
            target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"))
    private <T extends Event> T prts$postChunkLifecycleOnHost(IEventBus bus, T event,
                                                              Operation<T> original) {
        return MultiWorldTickRuntime.runOnHostWithLevel(this.level, () -> original.call(bus, event));
    }
}
