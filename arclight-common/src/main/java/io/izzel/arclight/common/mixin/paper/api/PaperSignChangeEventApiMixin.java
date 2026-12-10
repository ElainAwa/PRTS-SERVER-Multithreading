/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.SignChangeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.SignChangeEvent.class, remap = false)
public abstract class PaperSignChangeEventApiMixin {

    public java.util.List<net.kyori.adventure.text.Component> lines() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component line(int arg0) throws java.lang.IndexOutOfBoundsException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void line(int arg0, net.kyori.adventure.text.Component arg1) throws java.lang.IndexOutOfBoundsException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
