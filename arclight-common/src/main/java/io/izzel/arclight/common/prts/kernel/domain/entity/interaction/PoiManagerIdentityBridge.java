/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;

import java.lang.ref.WeakReference;

/** Bridge to a PoiManager's bound level and chunk cache lifecycle identity. */
public interface PoiManagerIdentityBridge {

    record OwnerStamp(WeakReference<ServerLevel> levelRef,
                      WeakReference<ServerChunkCache> cacheRef) {

        public ServerLevel level() {
            return levelRef == null ? null : levelRef.get();
        }

        public ServerChunkCache cache() {
            return cacheRef == null ? null : cacheRef.get();
        }
    }

    boolean bridge$bindActual(ServerLevel level, ServerChunkCache cache);

    ServerLevel bridge$ownerLevel();

    ServerChunkCache bridge$ownerCache();

    default OwnerStamp bridge$ownerStamp() {
        return null;
    }

    boolean bridge$isClosed();

    void bridge$invalidate();
}
