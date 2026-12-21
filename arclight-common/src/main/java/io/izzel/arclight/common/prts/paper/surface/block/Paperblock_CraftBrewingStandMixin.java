/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.bukkit.craftbukkit.v.block.CraftBrewingStand;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftBrewingStand.class, remap = false)
public abstract class Paperblock_CraftBrewingStandMixin {

    private CraftBrewingStand self() {
        return (CraftBrewingStand) (Object) this;
    }

    public int getRecipeBrewTime() {
        return PaperBlockHelpers.BrewingStands.getRecipeBrewTime(this.snapshot());
    }

    public void setRecipeBrewTime(int arg0) {
        PaperBlockHelpers.BrewingStands.setRecipeBrewTime(this.snapshot(), arg0);
    }

    private BrewingStandBlockEntity snapshot() {
        return (BrewingStandBlockEntity) ((CraftBlockEntityStateBridge) (Object) this.self()).bridge$getSnapshot();
    }
}
