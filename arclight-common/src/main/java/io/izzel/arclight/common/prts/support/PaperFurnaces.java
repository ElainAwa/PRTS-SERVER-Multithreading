/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.AbstractFurnaceBlockEntityBridge;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftFurnace;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.inventory.CookingRecipe;

import java.util.Map;
import java.util.Optional;

public final class PaperFurnaces {

    private PaperFurnaces() {
    }

    public static int getRecipeUsedCount(AbstractFurnaceBlockEntity snapshot, NamespacedKey recipe) {
        return recipes(snapshot).getInt(CraftNamespacedKey.toMinecraft(recipe));
    }

    public static boolean hasRecipeUsedCount(AbstractFurnaceBlockEntity snapshot, NamespacedKey recipe) {
        return recipes(snapshot).containsKey(CraftNamespacedKey.toMinecraft(recipe));
    }

    public static void setRecipeUsedCount(
            CraftFurnace<?> furnace,
            AbstractFurnaceBlockEntity snapshot,
            CookingRecipe<?> recipe,
            int count
    ) {
        ResourceLocation key = CraftNamespacedKey.toMinecraft(recipe.getKey());
        Optional<RecipeHolder<?>> nmsRecipe = recipeManager(furnace).byKey(key);
        Preconditions.checkArgument(
            nmsRecipe.isPresent() && nmsRecipe.get().value() instanceof AbstractCookingRecipe,
            recipe.getKey() + " is not recognized as a valid and registered furnace recipe"
        );
        if (count > 0) {
            recipes(snapshot).put(key, count);
        } else {
            recipes(snapshot).removeInt(key);
        }
    }

    public static void setRecipesUsed(
            CraftFurnace<?> furnace,
            AbstractFurnaceBlockEntity snapshot,
            Map<CookingRecipe<?>, Integer> recipesUsed
    ) {
        recipes(snapshot).clear();
        recipesUsed.forEach((recipe, count) -> {
            if (count != null) {
                setRecipeUsedCount(furnace, snapshot, recipe, count);
            }
        });
    }

    private static Object2IntOpenHashMap<ResourceLocation> recipes(AbstractFurnaceBlockEntity snapshot) {
        return ((AbstractFurnaceBlockEntityBridge) snapshot).bridge$getRecipesUsed();
    }

    private static net.minecraft.world.item.crafting.RecipeManager recipeManager(CraftFurnace<?> furnace) {
        if (furnace.isPlaced()) {
            return ((CraftWorld) furnace.getWorld()).getHandle().getRecipeManager();
        }
        return ((CraftServer) Bukkit.getServer()).getServer().getRecipeManager();
    }
}
