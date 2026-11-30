/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;

/**
 * Internal bridge to the real point-of-interest manager's actual lifecycle identity. The manager
 * owns the references; this bridge only binds, reads and closes them. It is not an access right
 * and it does not make any record part of a world.
 */
public interface PoiManagerIdentityBridge {

    /** Binds the actual level once and, when given, the actual cache once. False for null level,
     * a different live owner or a closed identity; a cleared weak owner is never replaced. */
    boolean bridge$bindActual(ServerLevel level, ServerChunkCache cache);

    /** The reachable actual level, or null when unbound, cleared or closed. */
    ServerLevel bridge$ownerLevel();

    /** The reachable actual cache, or null when only the level was bound or the cache was cleared. */
    ServerChunkCache bridge$ownerCache();

    boolean bridge$isClosed();

    /** Permanently closes the identity; no later bind is accepted. */
    void bridge$invalidate();
}
