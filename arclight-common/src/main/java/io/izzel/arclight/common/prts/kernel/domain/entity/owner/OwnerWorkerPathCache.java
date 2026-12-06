/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.level.pathfinder.PathTypeCache;

/** Supplies search-local caches reused per worker thread and cleared before each search so
 * coordinate-only entries never survive world or block changes without 48 KB per-search allocation. */
public final class OwnerWorkerPathCache {

    private static final ThreadLocal<PathTypeCache> LOCAL = ThreadLocal.withInitial(PathTypeCache::new);

    private OwnerWorkerPathCache() {
    }

    /** Returns an empty cache owned by the current worker thread for the current pathfinding context. */
    public static PathTypeCache borrow() {
        PathTypeCache cache = LOCAL.get();
        if (cache instanceof ResettablePathTypeCache resettable) {
            resettable.prts$reset();
            return cache;
        }
        return new PathTypeCache();
    }
}
