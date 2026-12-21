/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.item;

import net.minecraft.advancements.critereon.BlockPredicate;

import java.util.List;

public interface AdventureModePredicateBridge {

    default List<BlockPredicate> bridge$getPredicates() {
        throw new AssertionError();
    }
}
