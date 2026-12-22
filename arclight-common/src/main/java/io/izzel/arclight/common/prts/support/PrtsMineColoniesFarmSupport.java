/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.lang.reflect.Method;

/**
 * Reflection bridge for optional MineColonies farm-field compatibility fixes. Keeps the mod
 * optional at compile time while caching resolved accessors per runtime class.
 */
public final class PrtsMineColoniesFarmSupport {

    private static final ClassValue<ColonyAccess> COLONY_ACCESS = new ClassValue<>() {
        @Override
        protected ColonyAccess computeValue(Class<?> type) {
            return new ColonyAccess(
                findNoArg(type, "getWorld"),
                findNoArg(type, "getServerBuildingManager"),
                findNoArg(type, "markDirty")
            );
        }
    };

    private static final ClassValue<Method> MARK_EXTENSIONS_DIRTY = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            return findNoArg(type, "markBuildingExtensionsDirty");
        }
    };

    private static final ClassValue<Method> EXTENSION_POSITION = new ClassValue<>() {
        @Override
        protected Method computeValue(Class<?> type) {
            return findNoArg(type, "getPosition");
        }
    };

    private PrtsMineColoniesFarmSupport() {
    }

    /** Returns whether the state carries {@link DoubleBlockHalf#UPPER}. */
    public static boolean isUpperScarecrowHalf(BlockState state) {
        return state != null
            && state.getOptionalValue(BlockStateProperties.DOUBLE_BLOCK_HALF).orElse(null) == DoubleBlockHalf.UPPER;
    }

    /** Returns whether the state carries {@link DoubleBlockHalf#LOWER}. */
    public static boolean isLowerScarecrowHalf(BlockState state) {
        return state != null
            && state.getOptionalValue(BlockStateProperties.DOUBLE_BLOCK_HALF).orElse(null) == DoubleBlockHalf.LOWER;
    }

    /** Reads {@code IColony.getWorld()} from an optional MineColonies colony instance. */
    public static Level colonyWorld(Object colony) {
        if (colony == null) {
            return null;
        }
        Method getWorld = COLONY_ACCESS.get(colony.getClass()).getWorld;
        if (getWorld == null) {
            return null;
        }
        try {
            Object world = getWorld.invoke(colony);
            return world instanceof Level level ? level : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Reads {@code IBuildingExtension.getPosition()} from an optional MineColonies extension. */
    public static BlockPos extensionPosition(Object extension) {
        if (extension == null) {
            return null;
        }
        Method getPosition = EXTENSION_POSITION.get(extension.getClass());
        if (getPosition == null) {
            return null;
        }
        try {
            Object pos = getPosition.invoke(extension);
            return pos instanceof BlockPos blockPos ? blockPos : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Marks building extensions and colony state dirty so seed updates replicate to clients. */
    public static void markBuildingExtensionsDirty(Object colony) {
        if (colony == null) {
            return;
        }
        ColonyAccess access = COLONY_ACCESS.get(colony.getClass());
        if (access.getServerBuildingManager != null) {
            try {
                Object manager = access.getServerBuildingManager.invoke(colony);
                if (manager != null) {
                    Method markDirty = MARK_EXTENSIONS_DIRTY.get(manager.getClass());
                    if (markDirty != null) {
                        markDirty.invoke(manager);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (access.markDirty != null) {
            try {
                access.markDirty.invoke(colony);
            } catch (Throwable ignored) {
            }
        }
    }

    private static Method findNoArg(Class<?> type, String name) {
        try {
            Method method = type.getMethod(name);
            method.setAccessible(true);
            return method;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private record ColonyAccess(Method getWorld, Method getServerBuildingManager, Method markDirty) {
    }
}
