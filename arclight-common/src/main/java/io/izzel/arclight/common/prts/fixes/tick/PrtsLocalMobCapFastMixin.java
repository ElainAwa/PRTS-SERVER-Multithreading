/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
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
    private int[] prts$commitFlatCaps;

    @Unique
    private java.util.IdentityHashMap<ServerPlayer, int[]> prts$commitPlayerCounts;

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
        MobCategory[] cats = MobCategory.values();
        java.util.IdentityHashMap<ServerPlayer, int[]> commitMap =
            new java.util.IdentityHashMap<>(Math.max(16, this.playerMobCounts.size() * 2));
        for (Map.Entry<ServerPlayer, ?> entry : this.playerMobCounts.entrySet()) {
            ServerPlayer sp = entry.getKey();
            Object mcObj = entry.getValue();
            if (sp != null && mcObj != null) {
                if (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb) {
                    mb.prts$syncFromCounts();
                    int[] snap = new int[cats.length];
                    for (int c = 0; c < cats.length; c++) {
                        snap[c] = mb.prts$getCount(cats[c]);
                    }
                    commitMap.put(sp, snap);
                }
                this.prts$concurrentPlayerCounts.put(sp, mcObj);
            }
        }
        this.prts$commitPlayerCounts = commitMap;
    }

    @Override
    public void prts$installFlatCaps(java.util.IdentityHashMap<ServerPlayer, Integer> idxMap, int[] flatCounts) {
        this.prts$flatPlayerIdx = idxMap;
        this.prts$flatCaps = new java.util.concurrent.atomic.AtomicIntegerArray(flatCounts);
        this.prts$commitFlatCaps = flatCounts.clone();
        this.prts$fastCapsMode = true;
    }

    @Override
    public void prts$syncFlatCapsFromCommit() {
        if (this.prts$fastCapsMode) {
            int[] committed = this.prts$commitFlatCaps;
            java.util.concurrent.atomic.AtomicIntegerArray flat = this.prts$flatCaps;
            if (committed != null && flat != null) {
                int len = Math.min(committed.length, flat.length());
                for (int i = 0; i < len; i++) {
                    flat.set(i, committed[i]);
                }
            }
            return;
        }
        java.util.IdentityHashMap<ServerPlayer, int[]> commitMap = this.prts$commitPlayerCounts;
        if (commitMap == null || commitMap.isEmpty()) {
            return;
        }
        MobCategory[] cats = MobCategory.values();
        for (Map.Entry<ServerPlayer, int[]> entry : commitMap.entrySet()) {
            Object mcObj = this.playerMobCounts.get(entry.getKey());
            if (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb) {
                int[] arr = entry.getValue();
                for (int c = 0; c < cats.length; c++) {
                    mb.prts$setCount(cats[c], arr[c]);
                }
            }
        }
    }

    @Override
    public boolean prts$canSpawnWithLimit(MobCategory category, ChunkPos pos, int limit) {
        if (limit <= 0) {
            return false;
        }
        if (this.prts$fastCapsMode) {
            long key = pos.toLong();
            List<ServerPlayer> players = this.prts$concurrentNear.get(key);
            if (players == null) {
                players = this.chunkMap.getPlayersCloseForSpawning(pos);
                this.prts$concurrentNear.put(key, players);
            }
            int ord = category.ordinal();
            java.util.IdentityHashMap<ServerPlayer, Integer> idxMap = this.prts$flatPlayerIdx;
            java.util.concurrent.atomic.AtomicIntegerArray caps = this.prts$flatCaps;
            java.util.IdentityHashMap<ServerPlayer, int[]> extra = this.prts$commitPlayerCounts;
            for (int i = 0, n = players.size(); i < n; i++) {
                ServerPlayer sp = players.get(i);
                Integer pIdx = idxMap.get(sp);
                if (pIdx != null) {
                    if (caps.get(pIdx * PRTS$CAT_LEN + ord) < limit) {
                        return true;
                    }
                } else {
                    int[] arr = extra != null ? extra.get(sp) : null;
                    if (arr == null || arr[ord] < limit) {
                        return true;
                    }
                }
            }
            return false;
        }
        List<ServerPlayer> players = this.playersNearChunk.computeIfAbsent(pos.toLong(),
            k -> this.chunkMap.getPlayersCloseForSpawning(pos));
        for (int i = 0, n = players.size(); i < n; i++) {
            Object mcObj = this.playerMobCounts.get(players.get(i));
            if (mcObj == null) {
                return true;
            }
            if (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb
                && mb.prts$getCount(category) < limit) {
                return true;
            }
        }
        return false;
    }

    // Keep vanilla LocalMobCapCalculator.canSpawn/addMob consistent when fastCapsMode bypasses playerMobCounts.
    @WrapMethod(method = "canSpawn(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/world/level/ChunkPos;)Z")
    private boolean prts$wrapFastCanSpawn(MobCategory category, ChunkPos pos, Operation<Boolean> original) {
        if (this.prts$fastCapsMode) {
            return prts$canSpawnWithLimit(category, pos, category.getMaxInstancesPerChunk());
        }
        return original.call(category, pos);
    }

    @WrapMethod(method = "addMob(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/entity/MobCategory;)V")
    private void prts$wrapFastAddMob(ChunkPos pos, MobCategory category, Operation<Void> original) {
        if (!this.prts$fastCapsMode) {
            original.call(pos, category);
            return;
        }
        long key = pos.toLong();
        List<ServerPlayer> players = this.prts$concurrentNear.get(key);
        if (players == null) {
            players = this.chunkMap.getPlayersCloseForSpawning(pos);
            this.prts$concurrentNear.put(key, players);
        }
        int ord = category.ordinal();
        java.util.IdentityHashMap<ServerPlayer, Integer> idxMap = this.prts$flatPlayerIdx;
        java.util.concurrent.atomic.AtomicIntegerArray caps = this.prts$flatCaps;
        int[] commitCaps = this.prts$commitFlatCaps;
        for (int i = 0, n = players.size(); i < n; i++) {
            ServerPlayer sp = players.get(i);
            Integer pIdx = idxMap.get(sp);
            if (pIdx != null) {
                int slot = pIdx * PRTS$CAT_LEN + ord;
                caps.incrementAndGet(slot);
                if (commitCaps != null && slot < commitCaps.length) {
                    commitCaps[slot]++;
                }
            } else {
                java.util.IdentityHashMap<ServerPlayer, int[]> extra = this.prts$commitPlayerCounts;
                if (extra == null) {
                    extra = new java.util.IdentityHashMap<>(8);
                    this.prts$commitPlayerCounts = extra;
                }
                int[] arr = extra.get(sp);
                if (arr == null) {
                    arr = new int[PRTS$CAT_LEN];
                    extra.put(sp, arr);
                }
                arr[ord]++;
            }
        }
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
    public boolean prts$canSpawnParallel(MobCategory category, ChunkPos pos, int limit) {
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
                if (pIdx == null || caps.get(pIdx * PRTS$CAT_LEN + ord) < limit) {
                    return true;
                }
            }
            return false;
        }
        for (int i = 0, n = players.size(); i < n; i++) {
            Object mcObj = this.prts$concurrentPlayerCounts.get(players.get(i));
            if (mcObj == null
                || (mcObj instanceof NaturalSpawnerParallelRuntime.MobCountsBridge mb
                    && mb.prts$canSpawnAtomic(category, limit))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean prts$tryCommitLocalMob(ChunkPos pos, MobCategory category, int limit) {
        if (limit <= 0) {
            return false;
        }
        long key = pos.toLong();
        List<ServerPlayer> players = this.prts$concurrentNear.get(key);
        if (players == null) {
            players = this.chunkMap.getPlayersCloseForSpawning(pos);
            this.prts$concurrentNear.put(key, players);
        }
        if (players.isEmpty()) {
            return false;
        }
        int ord = category.ordinal();
        if (this.prts$fastCapsMode) {
            java.util.IdentityHashMap<ServerPlayer, Integer> idxMap = this.prts$flatPlayerIdx;
            int[] caps = this.prts$commitFlatCaps;
            java.util.IdentityHashMap<ServerPlayer, int[]> extra = this.prts$commitPlayerCounts;
            boolean allowed = false;
            for (int i = 0, n = players.size(); i < n; i++) {
                ServerPlayer sp = players.get(i);
                Integer pIdx = idxMap.get(sp);
                if (pIdx != null) {
                    if (caps[pIdx * PRTS$CAT_LEN + ord] < limit) {
                        allowed = true;
                        break;
                    }
                } else {
                    int[] arr = extra != null ? extra.get(sp) : null;
                    if (arr == null || arr[ord] < limit) {
                        allowed = true;
                        break;
                    }
                }
            }
            if (!allowed) {
                return false;
            }
            for (int i = 0, n = players.size(); i < n; i++) {
                ServerPlayer sp = players.get(i);
                Integer pIdx = idxMap.get(sp);
                if (pIdx != null) {
                    caps[pIdx * PRTS$CAT_LEN + ord]++;
                } else {
                    if (extra == null) {
                        extra = new java.util.IdentityHashMap<>(8);
                        this.prts$commitPlayerCounts = extra;
                    }
                    int[] arr = extra.get(sp);
                    if (arr == null) {
                        arr = new int[PRTS$CAT_LEN];
                        extra.put(sp, arr);
                    }
                    arr[ord]++;
                }
            }
            return true;
        }
        java.util.IdentityHashMap<ServerPlayer, int[]> commitMap = this.prts$commitPlayerCounts;
        if (commitMap == null) {
            commitMap = new java.util.IdentityHashMap<>(Math.max(16, players.size() * 2));
            this.prts$commitPlayerCounts = commitMap;
        }
        boolean allowed = false;
        for (int i = 0, n = players.size(); i < n; i++) {
            int[] arr = commitMap.get(players.get(i));
            if (arr == null || arr[ord] < limit) {
                allowed = true;
                break;
            }
        }
        if (!allowed) {
            return false;
        }
        for (int i = 0, n = players.size(); i < n; i++) {
            ServerPlayer sp = players.get(i);
            int[] arr = commitMap.get(sp);
            if (arr == null) {
                arr = new int[PRTS$CAT_LEN];
                commitMap.put(sp, arr);
            }
            arr[ord]++;
        }
        return true;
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
                        mb.prts$syncFromCounts();
                    }
                }
            }
        }
    }
}
