/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Exposes pre-populated chunk-to-nearby-players cache writes, zero-boxing batch mob-count merges,
 * and lock-free parallel mob-cap probes on LocalMobCapCalculator for NaturalSpawnerParallelRuntime. */
@Mixin(LocalMobCapCalculator.class)
public abstract class PrtsLocalMobCapFastMixin implements NaturalSpawnerParallelRuntime.LocalMobCapBridge {

    @Shadow
    @Final
    private Long2ObjectMap<List<ServerPlayer>> playersNearChunk;

    @Shadow
    @Final
    private Map<ServerPlayer, ?> playerMobCounts;

    @Shadow
    @Final
    private net.minecraft.server.level.ChunkMap chunkMap;

    @Shadow
    public abstract void addMob(ChunkPos pos, MobCategory category);

    @Unique
    private final ConcurrentLongObjectMap<List<ServerPlayer>> prts$concurrentNear = new ConcurrentLongObjectMap<>(4096);

    @Unique
    private final ConcurrentHashMap<ServerPlayer, Object> prts$concurrentPlayerCounts = new ConcurrentHashMap<>(512);

    @Unique
    private java.util.IdentityHashMap<ServerPlayer, Integer> prts$flatPlayerIdx;

    @Unique
    private java.util.concurrent.atomic.AtomicIntegerArray prts$flatCaps;

    @Unique
    private volatile boolean prts$fastCapsMode;

    @Unique
    private static final int PRTS$CAT_LEN = MobCategory.values().length;

    @Unique
    private boolean prts$viewsPrepared;

    @Override
    public void prts$prepareParallelViews() {
        if (this.prts$fastCapsMode || this.prts$viewsPrepared) {
            return;
        }
        this.prts$viewsPrepared = true;
        for (Long2ObjectMap.Entry<List<ServerPlayer>> entry : this.playersNearChunk.long2ObjectEntrySet()) {
            this.prts$concurrentNear.put(entry.getLongKey(), entry.getValue());
        }
        for (Map.Entry<ServerPlayer, ?> entry : this.playerMobCounts.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                this.prts$concurrentPlayerCounts.put(entry.getKey(), entry.getValue());
            }
        }
    }

    @Override
    public void prts$installFlatCaps(java.util.IdentityHashMap<ServerPlayer, Integer> idxMap, int[] flatCounts) {
        this.prts$flatPlayerIdx = idxMap;
        this.prts$flatCaps = new java.util.concurrent.atomic.AtomicIntegerArray(flatCounts);
        this.prts$fastCapsMode = true;
    }

    @Override
    public void prts$putPlayersNear(long chunkPosLong, List<ServerPlayer> players) {
        this.playersNearChunk.put(chunkPosLong, players);
        this.prts$concurrentNear.put(chunkPosLong, players);
    }

    @Override
    public void prts$addMobsBatch(long chunkPosLong, List<ServerPlayer> players,
                                  int[] counts, MobCategory[] categories) {
        this.playersNearChunk.put(chunkPosLong, players);
        this.prts$concurrentNear.put(chunkPosLong, players);
        int firstInitCat = -1;
        for (int p = 0, pn = players.size(); p < pn; p++) {
            if (this.playerMobCounts.get(players.get(p)) == null) {
                for (int c = 0; c < categories.length; c++) {
                    if (counts[c] > 0) {
                        this.addMob(new ChunkPos(chunkPosLong), categories[c]);
                        firstInitCat = c;
                        break;
                    }
                }
                break;
            }
        }
        for (int p = 0, pn = players.size(); p < pn; p++) {
            ServerPlayer sp = players.get(p);
            Object mcObj = this.playerMobCounts.get(sp);
            if (mcObj != null) {
                this.prts$concurrentPlayerCounts.put(sp, mcObj);
            }
            if (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb) {
                for (int c = 0; c < categories.length; c++) {
                    int n = c == firstInitCat ? counts[c] - 1 : counts[c];
                    if (n > 0) {
                        mb.prts$addMany(categories[c], n);
                    }
                }
            }
        }
    }

    @Override
    public boolean prts$canSpawnParallel(MobCategory category, ChunkPos pos) {
        long key = pos.toLong();
        List<ServerPlayer> players = this.prts$concurrentNear.get(key);
        if (players == null) {
            players = this.prts$concurrentNear.computeIfAbsent(key, () -> this.chunkMap.getPlayersCloseForSpawning(pos));
        }
        if (this.prts$fastCapsMode) {
            int ord = category.ordinal();
            int max = category.getMaxInstancesPerChunk();
            java.util.IdentityHashMap<ServerPlayer, Integer> idxMap = this.prts$flatPlayerIdx;
            java.util.concurrent.atomic.AtomicIntegerArray caps = this.prts$flatCaps;
            for (int i = 0, n = players.size(); i < n; i++) {
                Integer pIdx = idxMap.get(players.get(i));
                if (pIdx == null || caps.get(pIdx * PRTS$CAT_LEN + ord) < max) {
                    return true;
                }
            }
            return false;
        }
        for (int i = 0, n = players.size(); i < n; i++) {
            Object mcObj = this.prts$concurrentPlayerCounts.get(players.get(i));
            if (mcObj == null
                || (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb
                    && mb.prts$canSpawnAtomic(category))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void prts$addMobParallel(ChunkPos pos, MobCategory category) {
        long key = pos.toLong();
        List<ServerPlayer> players = this.prts$concurrentNear.get(key);
        if (players == null) {
            players = this.prts$concurrentNear.computeIfAbsent(key, () -> this.chunkMap.getPlayersCloseForSpawning(pos));
        }
        if (this.prts$fastCapsMode) {
            int ord = category.ordinal();
            java.util.IdentityHashMap<ServerPlayer, Integer> idxMap = this.prts$flatPlayerIdx;
            java.util.concurrent.atomic.AtomicIntegerArray caps = this.prts$flatCaps;
            for (int i = 0, n = players.size(); i < n; i++) {
                Integer pIdx = idxMap.get(players.get(i));
                if (pIdx != null) {
                    caps.incrementAndGet(pIdx * PRTS$CAT_LEN + ord);
                }
            }
            return;
        }
        boolean anyMissing = false;
        for (int i = 0, n = players.size(); i < n; i++) {
            Object mcObj = this.prts$concurrentPlayerCounts.get(players.get(i));
            if (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb) {
                mb.prts$incrementAtomic(category);
            } else {
                anyMissing = true;
            }
        }
        if (anyMissing) {
            synchronized (this) {
                this.addMob(pos, category);
                for (int i = 0, n = players.size(); i < n; i++) {
                    ServerPlayer sp = players.get(i);
                    Object mcObj = this.playerMobCounts.get(sp);
                    if (mcObj != null && this.prts$concurrentPlayerCounts.putIfAbsent(sp, mcObj) == null
                        && mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb) {
                        mb.prts$incrementAtomic(category);
                    }
                }
            }
        }
    }
}
