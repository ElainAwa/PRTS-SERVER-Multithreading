/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

/** Bridge implemented by PathTypeCache to clear entries in place for worker-local cache reuse. */
public interface ResettablePathTypeCache {

    /** Clears all cached path types so the backing arrays can be reused without re-allocation. */
    void prts$reset();
}
