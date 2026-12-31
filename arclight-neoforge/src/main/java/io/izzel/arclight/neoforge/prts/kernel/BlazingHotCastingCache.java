/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import io.izzel.arclight.common.bridge.core.world.item.crafting.RecipeManagerBridge;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe bounded candidate cache for Create: Blazing Hot casting spout lookups,
 * invalidated whenever RecipeManager identity or mutation epoch changes. */
public final class BlazingHotCastingCache {

    /** Sentinel returned when the cache cannot handle a call and the original method must run. */
    public static final int FALLBACK_AMOUNT = Integer.MIN_VALUE;

    /** Sentinel object returned when findRecipe cannot use the cache and must run the original method. */
    public static final Object FALLBACK_RECIPE = new Object();

    private static final int MAX_ENTRIES = 4096;
    private static final RecipeHolder<?>[] EMPTY_HOLDERS = new RecipeHolder<?>[0];
    private static final int[] EMPTY_AMOUNTS = new int[0];
    private static final CachedCandidates EMPTY_CANDIDATES = new CachedCandidates(EMPTY_HOLDERS, EMPTY_AMOUNTS);

    private record CastingKey(Item item, Fluid fluid) {
    }

    private record CachedCandidates(RecipeHolder<?>[] holders, int[] amounts) {
    }

    private record CacheSnapshot(RecipeManager manager, long epoch,
                                 ConcurrentHashMap<CastingKey, CachedCandidates> map) {
    }

    private static final class Handles {
        final RecipeType<?> castingType;
        final MethodHandle mfsFluid;
        final MethodHandle mfsAmount;
        final MethodHandle mfsComponents;
        final MethodHandle multiAmountGetInt;
        final MethodHandle recipeRequiredFluid;
        final MethodHandle matchFilter;

        Handles(RecipeType<?> castingType, MethodHandle mfsFluid, MethodHandle mfsAmount,
                MethodHandle mfsComponents, MethodHandle multiAmountGetInt,
                MethodHandle recipeRequiredFluid, MethodHandle matchFilter) {
            this.castingType = castingType;
            this.mfsFluid = mfsFluid;
            this.mfsAmount = mfsAmount;
            this.mfsComponents = mfsComponents;
            this.multiAmountGetInt = multiAmountGetInt;
            this.recipeRequiredFluid = recipeRequiredFluid;
            this.matchFilter = matchFilter;
        }
    }

    private static volatile CacheSnapshot snapshot;
    private static volatile Handles resolvedHandles;
    private static volatile boolean handlesInitAttempted;

    private BlazingHotCastingCache() {
    }

    /** Fast path for CastingBySpoutImpl.getRequiredAmountForItem; returns FALLBACK_AMOUNT to delegate. */
    public static int getRequiredAmountForItem(Level level, ItemStack stack, Object multiFluidStack) {
        if (!KernelSettings.modParallelFast() || level == null || stack == null || multiFluidStack == null
                || !stack.isComponentsPatchEmpty()) {
            return FALLBACK_AMOUNT;
        }
        Handles h = handles(multiFluidStack.getClass().getClassLoader());
        if (h == null) {
            return FALLBACK_AMOUNT;
        }
        try {
            @SuppressWarnings("unchecked")
            Holder<Fluid> fluidHolder = (Holder<Fluid>) h.mfsFluid.invoke(multiFluidStack);
            DataComponentPatch fluidPatch = (DataComponentPatch) h.mfsComponents.invoke(multiFluidStack);
            if (fluidHolder == null || fluidPatch == null || !fluidPatch.isEmpty()) {
                return FALLBACK_AMOUNT;
            }
            Object multiAmount = h.mfsAmount.invoke(multiFluidStack);
            int fluidAmount = multiAmount != null ? (int) h.multiAmountGetInt.invoke(multiAmount) : 0;
            if (fluidAmount <= 0 || fluidHolder.value() == Fluids.EMPTY) {
                return -1;
            }
            CachedCandidates cand = lookup(level, stack, fluidHolder, h);
            int[] amounts = cand.amounts;
            for (int i = 0; i < amounts.length; i++) {
                if (fluidAmount >= amounts[i]) {
                    return amounts[i];
                }
            }
            return -1;
        } catch (Throwable ignored) {
            return FALLBACK_AMOUNT;
        }
    }

    /** Fast path for CastingBySpoutImpl.findRecipe; returns FALLBACK_RECIPE to delegate, or null/RecipeHolder. */
    public static Object findRecipe(Object depot, Level level, int amountOverride,
                                    ItemStack stack, Object multiFluidStack) {
        if (!KernelSettings.modParallelFast() || depot == null || level == null
                || stack == null || multiFluidStack == null || !stack.isComponentsPatchEmpty()) {
            return FALLBACK_RECIPE;
        }
        Handles h = handles(multiFluidStack.getClass().getClassLoader());
        if (h == null || h.matchFilter == null) {
            return FALLBACK_RECIPE;
        }
        try {
            @SuppressWarnings("unchecked")
            Holder<Fluid> fluidHolder = (Holder<Fluid>) h.mfsFluid.invoke(multiFluidStack);
            DataComponentPatch fluidPatch = (DataComponentPatch) h.mfsComponents.invoke(multiFluidStack);
            if (fluidHolder == null || fluidPatch == null || !fluidPatch.isEmpty()) {
                return FALLBACK_RECIPE;
            }
            if (amountOverride <= 0 || fluidHolder.value() == Fluids.EMPTY) {
                return null;
            }
            CachedCandidates cand = lookup(level, stack, fluidHolder, h);
            RecipeHolder<?>[] holders = cand.holders;
            int[] amounts = cand.amounts;
            RecipeHolder<?> matched = null;
            for (int i = holders.length - 1; i >= 0; i--) {
                if (amountOverride >= amounts[i]) {
                    matched = holders[i];
                    break;
                }
            }
            if (matched == null) {
                return null;
            }
            boolean filterOk = (boolean) h.matchFilter.invoke(depot, matched.value());
            return filterOk ? matched : null;
        } catch (Throwable ignored) {
            return FALLBACK_RECIPE;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CachedCandidates lookup(Level level, ItemStack stack, Holder<Fluid> fluidHolder,
                                           Handles h) throws Throwable {
        RecipeManager rm = level.getRecipeManager();
        long epoch = (Object) rm instanceof RecipeManagerBridge bridge ? bridge.prts$recipeEpoch() : 0L;
        CacheSnapshot snap = snapshot;
        if (snap == null || snap.manager != rm || snap.epoch != epoch) {
            synchronized (BlazingHotCastingCache.class) {
                snap = snapshot;
                if (snap == null || snap.manager != rm || snap.epoch != epoch) {
                    snap = new CacheSnapshot(rm, epoch, new ConcurrentHashMap<>(256));
                    snapshot = snap;
                }
            }
        }
        CastingKey key = new CastingKey(stack.getItem(), fluidHolder.value());
        CachedCandidates cached = snap.map.get(key);
        if (cached != null) {
            return cached;
        }
        List<RecipeHolder<Recipe<SingleRecipeInput>>> recipes = rm.getRecipesFor(
            (RecipeType) h.castingType, new SingleRecipeInput(stack), level);
        CachedCandidates computed = buildCandidates(recipes, fluidHolder, h);
        if (snap.map.size() < MAX_ENTRIES) {
            snap.map.putIfAbsent(key, computed);
        }
        return computed;
    }

    private static CachedCandidates buildCandidates(
            List<RecipeHolder<Recipe<SingleRecipeInput>>> recipes,
            Holder<Fluid> fluidHolder, Handles h) throws Throwable {
        if (recipes == null || recipes.isEmpty()) {
            return EMPTY_CANDIDATES;
        }
        FluidStack probe = new FluidStack(fluidHolder, 1);
        List<RecipeHolder<?>> matchedHolders = null;
        int[] tmpAmounts = null;
        int count = 0;
        for (int i = 0, n = recipes.size(); i < n; i++) {
            RecipeHolder<?> holder = recipes.get(i);
            SizedFluidIngredient required = (SizedFluidIngredient) h.recipeRequiredFluid.invoke(holder.value());
            if (required != null && required.ingredient().test(probe)) {
                if (matchedHolders == null) {
                    matchedHolders = new ArrayList<>(2);
                    tmpAmounts = new int[4];
                }
                if (count == tmpAmounts.length) {
                    tmpAmounts = java.util.Arrays.copyOf(tmpAmounts, tmpAmounts.length << 1);
                }
                matchedHolders.add(holder);
                tmpAmounts[count++] = required.amount();
            }
        }
        if (count == 0) {
            return EMPTY_CANDIDATES;
        }
        return new CachedCandidates(
            matchedHolders.toArray(new RecipeHolder<?>[count]),
            java.util.Arrays.copyOf(tmpAmounts, count));
    }

    private static Handles handles(ClassLoader loader) {
        Handles h = resolvedHandles;
        if (h != null) {
            return h;
        }
        if (handlesInitAttempted) {
            return resolvedHandles;
        }
        synchronized (BlazingHotCastingCache.class) {
            if (handlesInitAttempted) {
                return resolvedHandles;
            }
            try {
                ClassLoader cl = loader != null ? loader : BlazingHotCastingCache.class.getClassLoader();
                MethodHandles.Lookup lk = MethodHandles.publicLookup();
                Class<?> recipeTypesCls = Class.forName("com.dudko.blazinghot.registry.BlazingRecipeTypes", false, cl);
                Field castingField = recipeTypesCls.getField("CASTING");
                Object castingEntry = castingField.get(null);
                RecipeType<?> castingType = (RecipeType<?>) castingEntry.getClass().getMethod("getType").invoke(castingEntry);

                Class<?> mfsCls = Class.forName(
                    "com.dudko.blazinghot.foundation.multiloader.fluid.MultiFluidStack", false, cl);
                Class<?> multiAmtCls = Class.forName(
                    "com.dudko.blazinghot.foundation.multiloader.fluid.MultiAmount", false, cl);
                Class<?> recipeCls = Class.forName(
                    "com.dudko.blazinghot.content.casting.casting_depot.recipe.CastingRecipe", false, cl);
                Class<?> implCls = Class.forName(
                    "com.dudko.blazinghot.content.casting.casting_depot.neoforge.CastingBySpoutImpl", false, cl);
                Class<?> depotCls = Class.forName(
                    "com.dudko.blazinghot.content.casting.casting_depot.CastingDepotBlockEntity", false, cl);

                MethodHandle mfsFluid = lk.unreflect(mfsCls.getMethod("fluid"));
                MethodHandle mfsAmount = lk.unreflect(mfsCls.getMethod("amount"));
                MethodHandle mfsComponents = lk.unreflect(mfsCls.getMethod("components"));
                MethodHandle multiAmountGetInt = lk.unreflect(multiAmtCls.getMethod("getInt"));
                MethodHandle recipeRequiredFluid = lk.unreflect(recipeCls.getMethod("getRequiredFluid"));
                Method matchFilterMethod = implCls.getMethod("matchFilter", depotCls, recipeCls);
                MethodHandle matchFilter = lk.unreflect(matchFilterMethod);

                resolvedHandles = new Handles(castingType, mfsFluid, mfsAmount, mfsComponents,
                    multiAmountGetInt, recipeRequiredFluid, matchFilter);
            } catch (Throwable ignored) {
                resolvedHandles = null;
            } finally {
                handlesInitAttempted = true;
            }
            return resolvedHandles;
        }
    }

    /** Clears cached snapshots (intended for unit tests). */
    public static void resetForTests() {
        snapshot = null;
    }
}
