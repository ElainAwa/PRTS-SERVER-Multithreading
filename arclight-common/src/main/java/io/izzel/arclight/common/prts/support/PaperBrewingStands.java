/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.BrewingStandBlockEntityBridge;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.bukkit.craftbukkit.v.inventory.view.CraftBrewingStandView;

public final class PaperBrewingStands {

    private PaperBrewingStands() {
    }

    public static int getRecipeBrewTime(BrewingStandBlockEntity snapshot) {
        return ((BrewingStandBlockEntityBridge) snapshot).bridge$getRecipeBrewTime();
    }

    public static void setRecipeBrewTime(BrewingStandBlockEntity snapshot, int recipeBrewTime) {
        Preconditions.checkArgument(recipeBrewTime > 0, "recipeBrewTime must be positive");
        ((BrewingStandBlockEntityBridge) snapshot).bridge$setRecipeBrewTime(recipeBrewTime);
    }

    public static int getRecipeBrewTime(CraftBrewingStandView view) {
        BrewingStandBlockEntity stand = stand(view);
        return stand == null ? 400 : getRecipeBrewTime(stand);
    }

    public static void setRecipeBrewTime(CraftBrewingStandView view, int recipeBrewTime) {
        BrewingStandBlockEntity stand = stand(view);
        Preconditions.checkState(stand != null, "Recipe brew time requires a brewing stand block");
        setRecipeBrewTime(stand, recipeBrewTime);
    }

    private static BrewingStandBlockEntity stand(CraftBrewingStandView view) {
        var container = view.getHandle().slots.get(3).container;
        return container instanceof BrewingStandBlockEntity brewingStand ? brewingStand : null;
    }
}
