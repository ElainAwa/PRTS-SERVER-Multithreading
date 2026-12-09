/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.inventory.tooltip;

/**
 * The advanced and creative flags for an item tooltip.
 */
public interface TooltipContext {

    static TooltipContext create(boolean advanced, boolean creative) {
        return new TooltipContextImpl(advanced, creative);
    }

    static TooltipContext create() {
        return new TooltipContextImpl(false, false);
    }

    boolean isAdvanced();

    boolean isCreative();

    TooltipContext asAdvanced();

    TooltipContext asCreative();
}
