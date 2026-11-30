/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.level.pathfinder.PathTypeCache;

/** Supplies search-local caches: coordinate-only entries cannot survive world or block changes. */
public final class OwnerWorkerPathCache {

    private OwnerWorkerPathCache() {
    }

    /** Opens an empty cache for the current pathfinding context. */
    public static PathTypeCache borrow() {
        return new PathTypeCache();
    }
}
