/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import java.util.concurrent.atomic.AtomicInteger;

/** Assigns each MemoryModuleType instance a dense integer index so Brain memory reads use O(1)
 * array indexing instead of open-addressed hash probes. */
public interface PrtsMemoryModuleIndex {

    AtomicInteger COUNTER = new AtomicInteger();

    /** Allocates the next dense index for a newly constructed MemoryModuleType. */
    static int next() {
        return COUNTER.getAndIncrement();
    }

    /** Returns the dense array slot of this MemoryModuleType. */
    int prts$memoryIndex();
}
