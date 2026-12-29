/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Routes NeoForge ChunkEvent.Load to the primary server thread when FULL promotion runs on a
 * world worker, and defers dispatch past active parallel waves to avoid host/worker lock inversions. */
@Mixin(ChunkStatusTasks.class)
public abstract class PrtsChunkLoadHostEventMixin {

    @WrapOperation(
        method = "lambda$full$2",
        at = @At(value = "INVOKE", remap = false, target =
            "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"))
    private static <T extends Event> T prts$postChunkLoadOnHost(IEventBus bus, T event,
                                                                Operation<T> original) {
        if (event instanceof ChunkEvent chunkEvent
            && chunkEvent.getLevel() instanceof ServerLevel level) {
            if (OwnerReadDemand.deferChunkLifecycleIfInWave(() -> original.call(bus, event))) {
                return event;
            }
            return MultiWorldTickRuntime.runOnHostWithLevel(level, () -> original.call(bus, event));
        }
        return original.call(bus, event);
    }
}
