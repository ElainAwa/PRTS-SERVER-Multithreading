/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;
import java.util.Map;

/** Exposes pre-populated chunk-to-nearby-players cache writes and zero-boxing batch mob-count
 * merges on LocalMobCapCalculator for NaturalSpawnerParallelRuntime. */
@Mixin(LocalMobCapCalculator.class)
public abstract class PrtsLocalMobCapFastMixin implements NaturalSpawnerParallelRuntime.LocalMobCapBridge {

    @Shadow
    @Final
    private Long2ObjectMap<List<ServerPlayer>> playersNearChunk;

    @Shadow
    @Final
    private Map<ServerPlayer, ?> playerMobCounts;

    @Shadow
    public abstract void addMob(ChunkPos pos, MobCategory category);

    @Override
    public void prts$putPlayersNear(long chunkPosLong, List<ServerPlayer> players) {
        this.playersNearChunk.put(chunkPosLong, players);
    }

    @Override
    public void prts$addMobsBatch(long chunkPosLong, List<ServerPlayer> players,
                                  int[] counts, MobCategory[] categories) {
        this.playersNearChunk.put(chunkPosLong, players);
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
            Object mcObj = this.playerMobCounts.get(players.get(p));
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
}
