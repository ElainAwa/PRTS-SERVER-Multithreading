/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import com.google.common.base.Preconditions;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.schedule.Activity;
import org.bukkit.craftbukkit.v.entity.CraftGoat;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftGoat.class, remap = false)
public abstract class Paperentity_CraftGoatMixin {

    @Shadow
    public abstract Goat getHandle();

    public void ram(org.bukkit.entity.LivingEntity entity) {
        Preconditions.checkNotNull(entity, "entity");
        Goat handle = this.getHandle();
        handle.getBrain().setMemory(MemoryModuleType.RAM_TARGET, ((CraftLivingEntity) entity).getHandle().position());
        handle.getBrain().eraseMemory(MemoryModuleType.RAM_COOLDOWN_TICKS);
        handle.getBrain().eraseMemory(MemoryModuleType.BREED_TARGET);
        handle.getBrain().eraseMemory(MemoryModuleType.TEMPTING_PLAYER);
        handle.getBrain().setActiveActivityIfPossible(Activity.RAM);
    }
}
