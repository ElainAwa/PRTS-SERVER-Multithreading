/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.bukkit;

public interface CraftBlockStateBridge {

    default void bridge$requirePlaced() {
        throw new AssertionError();
    }

    default void bridge$ensureNoWorldGeneration() {
        throw new AssertionError();
    }
}
