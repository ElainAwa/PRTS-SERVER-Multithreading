/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The real point-of-interest manager owns its actual lifecycle identity. Behaviour: weak references
 * to the actual level and actual chunk cache are bound once and permanently closed by the real
 * close path; the original manager body, capacity and results are untouched. Why here: this is the
 * actual manager object, so its own fields are the narrowest place for the relation and no actor
 * world, global map or strong owner reference is introduced. Invariant: a bind is all-or-none;
 * null, a closed identity, a different or cleared live owner, and a cache whose own level is not
 * the given level bind nothing, and no record is made part of a world. */
package io.izzel.arclight.common.prts.fixes.poiidentity;

import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiManagerIdentityBridge;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.lang.ref.WeakReference;

@Mixin(PoiManager.class)
public abstract class PrtsPoiManagerIdentityMixin implements PoiManagerIdentityBridge {

    @Unique
    private volatile WeakReference<ServerLevel> prts$ownerLevel;
    @Unique
    private volatile WeakReference<ServerChunkCache> prts$ownerCache;
    @Unique
    private volatile OwnerStamp prts$stamp;
    @Unique
    private volatile boolean prts$closed;

    @Override
    public synchronized boolean bridge$bindActual(ServerLevel level, ServerChunkCache cache) {
        if (level == null || prts$closed) {
            return false;
        }
        if (cache != null && cache.getLevel() != level) {
            return false;
        }
        ServerLevel currentLevel = prts$ownerLevel == null ? null : prts$ownerLevel.get();
        ServerChunkCache currentCache = prts$ownerCache == null ? null : prts$ownerCache.get();
        if (prts$ownerLevel != null && currentLevel == null) {
            return false;
        }
        if (currentLevel != null && currentLevel != level) {
            return false;
        }
        if (currentCache != null && currentCache.getLevel() != currentLevel) {
            return false;
        }
        if (cache != null) {
            if (prts$ownerCache != null && currentCache == null) {
                return false;
            }
            if (currentCache != null && currentCache != cache) {
                return false;
            }
        }
        WeakReference<ServerLevel> levelRef = prts$ownerLevel;
        if (levelRef == null) {
            levelRef = new WeakReference<>(level);
            prts$ownerLevel = levelRef;
        }
        WeakReference<ServerChunkCache> cacheRef = prts$ownerCache;
        if (cache != null && cacheRef == null) {
            cacheRef = new WeakReference<>(cache);
            prts$ownerCache = cacheRef;
        }
        prts$stamp = new OwnerStamp(levelRef, cacheRef);
        return true;
    }

    @Override
    public ServerLevel bridge$ownerLevel() {
        if (prts$closed) {
            return null;
        }
        OwnerStamp stamp = prts$stamp;
        return stamp == null ? null : stamp.level();
    }

    @Override
    public ServerChunkCache bridge$ownerCache() {
        if (prts$closed) {
            return null;
        }
        OwnerStamp stamp = prts$stamp;
        return stamp == null ? null : stamp.cache();
    }

    @Override
    public OwnerStamp bridge$ownerStamp() {
        return prts$closed ? null : prts$stamp;
    }

    @Override
    public boolean bridge$isClosed() {
        return prts$closed;
    }

    @Override
    public synchronized void bridge$invalidate() {
        prts$closed = true;
        prts$stamp = null;
        prts$ownerLevel = null;
        prts$ownerCache = null;
    }
}
