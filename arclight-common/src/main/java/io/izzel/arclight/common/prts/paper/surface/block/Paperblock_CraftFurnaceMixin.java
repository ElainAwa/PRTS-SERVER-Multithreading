/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.prts.papersupport.PaperFurnaces;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.bukkit.craftbukkit.v.block.CraftFurnace;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftFurnace.class, remap = false)
public abstract class Paperblock_CraftFurnaceMixin {

    private CraftFurnace<?> self() {
        return (CraftFurnace<?>) (Object) this;
    }

    public double getCookSpeedMultiplier() {
        return PaperFurnaces.getCookSpeedMultiplier(this.snapshot());
    }

    public int getRecipeUsedCount(org.bukkit.NamespacedKey arg0) {
        return PaperFurnaces.getRecipeUsedCount(this.snapshot(), arg0);
    }

    public boolean hasRecipeUsedCount(org.bukkit.NamespacedKey arg0) {
        return PaperFurnaces.hasRecipeUsedCount(this.snapshot(), arg0);
    }

    public void setCookSpeedMultiplier(double arg0) {
        PaperFurnaces.setCookSpeedMultiplier(this.self(), this.snapshot(), arg0);
    }

    public void setRecipeUsedCount(org.bukkit.inventory.CookingRecipe arg0, int arg1) {
        PaperFurnaces.setRecipeUsedCount(this.self(), this.snapshot(), arg0, arg1);
    }

    public void setRecipesUsed(java.util.Map arg0) {
        PaperFurnaces.setRecipesUsed(this.self(), this.snapshot(), arg0);
    }

    private AbstractFurnaceBlockEntity snapshot() {
        return (AbstractFurnaceBlockEntity) ((CraftBlockEntityStateBridge) (Object) this.self()).bridge$getSnapshot();
    }
}
