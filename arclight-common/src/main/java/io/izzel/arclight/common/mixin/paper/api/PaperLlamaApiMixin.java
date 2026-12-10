/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Llama.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Llama.class, remap = false)
public interface PaperLlamaApiMixin {

    public default boolean inCaravan() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void joinCaravan(org.bukkit.entity.Llama arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void leaveCaravan() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Llama getCaravanHead() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasCaravanTail() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Llama getCaravanTail() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
