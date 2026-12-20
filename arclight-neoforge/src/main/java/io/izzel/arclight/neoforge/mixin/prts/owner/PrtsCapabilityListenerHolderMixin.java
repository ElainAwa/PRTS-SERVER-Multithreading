/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.capabilities.CapabilityListenerHolder;
import net.neoforged.neoforge.capabilities.ICapabilityInvalidationListener;
import org.spongepowered.asm.mixin.Mixin;

/** Guards NeoForge's per-level capability invalidation maps against concurrent registration and
 * invalidation when independent modded block-entity or entity waves query BlockCapabilityCache. */
@Mixin(value = CapabilityListenerHolder.class, remap = false)
public abstract class PrtsCapabilityListenerHolderMixin {

    @WrapMethod(method = "addListener", remap = false)
    private synchronized void prts$syncAddListener(BlockPos pos, ICapabilityInvalidationListener listener,
                                                   Operation<Void> original) {
        original.call(pos, listener);
    }

    @WrapMethod(method = "invalidatePos", remap = false)
    private synchronized void prts$syncInvalidatePos(BlockPos pos, Operation<Void> original) {
        original.call(pos);
    }

    @WrapMethod(method = "invalidateChunk", remap = false)
    private synchronized void prts$syncInvalidateChunk(ChunkPos pos, Operation<Void> original) {
        original.call(pos);
    }

    @WrapMethod(method = "clean", remap = false)
    private synchronized void prts$syncClean(Operation<Void> original) {
        original.call();
    }
}
