/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsMemoryModuleIndex;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Stamps each MemoryModuleType with a dense integer index at construction for O(1) Brain lookups. */
@Mixin(MemoryModuleType.class)
public abstract class PrtsMemoryModuleIndexMixin implements PrtsMemoryModuleIndex {

    @Unique
    private final int prts$memoryIndex = PrtsMemoryModuleIndex.next();

    @Override
    public int prts$memoryIndex() {
        return this.prts$memoryIndex;
    }
}
