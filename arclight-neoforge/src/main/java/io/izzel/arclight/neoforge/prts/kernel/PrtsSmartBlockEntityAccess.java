/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

/** Direct non-reflective bridge for Create SmartBlockEntity hot-path fields. */
public interface PrtsSmartBlockEntityAccess {

    /** Returns whether Create SmartBlockEntity has completed its initial setup. */
    boolean prts$isSmartInitialized();

    /** Returns whether all attached behaviours are passive-only (empty or BracketedBlockEntityBehaviour). */
    boolean prts$hasOnlyPassiveBehaviours();

    /** Decrements the lazy tick counter when positive and returns true; returns false when due. */
    boolean prts$tryDecrementLazyTickCounter();
}
