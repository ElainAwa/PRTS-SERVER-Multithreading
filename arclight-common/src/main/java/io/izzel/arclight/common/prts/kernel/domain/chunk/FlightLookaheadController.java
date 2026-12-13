/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;

/**
 * Projects bounded, auto-expiring forward lookahead chunk strips ahead of fast-flying players so
 * forward-corridor chunks reach FULL before entering the player's view circle without activating
 * entity or block ticking or leaking tickets on stop/teleport/logout.
 */
public final class FlightLookaheadController {

    private static final int MAX_WORLD_LOOKAHEAD_CHUNKS = 512;
    private static final long MIN_REFRESH_TICKS = 2L;

    private static final class PlayerState {
        int lastChunkX = Integer.MIN_VALUE;
        int lastChunkZ = Integer.MIN_VALUE;
        long lastEmitTick = Long.MIN_VALUE;
    }

    private static final class WorldState {
        final ConcurrentHashMap<Integer, PlayerState> players = new ConcurrentHashMap<>();
        final LongOpenHashSet scratch = new LongOpenHashSet(256);
    }

    private static final FlightLookaheadController INSTANCE = new FlightLookaheadController();

    private final ConcurrentHashMap<String, WorldState> worlds = new ConcurrentHashMap<>();

    private FlightLookaheadController() {
    }

    public static FlightLookaheadController instance() {
        return INSTANCE;
    }

    /**
     * Emits packed chunk coordinates in the forward corridor beyond a fast-moving player's view
     * distance, skipping already-FULL chunks and respecting a per-world global chunk budget.
     * Returns the number of tickets emitted on this call.
     */
    public int emitForPlayer(String worldId, int playerId, long gameTick,
                             LongPredicate isAlreadyFull, LongConsumer emitTicket) {
        if (worldId == null || emitTicket == null) {
            return 0;
        }
        PlayerFlightPredictor predictor = PlayerFlightPredictor.instance();
        PlayerFlightPredictor.FlightCorridor corridor = predictor.corridorForPlayer(worldId, playerId);
        if (corridor == null) {
            return 0;
        }
        WorldState world = worlds.computeIfAbsent(worldId, ignored -> new WorldState());
        PlayerState state = world.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        int curCx = (int) Math.floor(corridor.originX());
        int curCz = (int) Math.floor(corridor.originZ());
        boolean movedChunk = curCx != state.lastChunkX || curCz != state.lastChunkZ;
        if (!movedChunk && state.lastEmitTick != Long.MIN_VALUE && (gameTick - state.lastEmitTick) < MIN_REFRESH_TICKS) {
            return 0;
        }
        state.lastChunkX = curCx;
        state.lastChunkZ = curCz;
        state.lastEmitTick = gameTick;

        int playerCount = Math.max(1, predictor.trackedPlayerCount(worldId));
        int perPlayerBudget = Math.max(16, Math.min(192, MAX_WORLD_LOOKAHEAD_CHUNKS / playerCount));
        return projectCorridor(corridor, perPlayerBudget, world.scratch, isAlreadyFull, emitTicket);
    }

    static int projectCorridor(PlayerFlightPredictor.FlightCorridor corridor, int budget,
                               LongOpenHashSet dedup, LongPredicate isAlreadyFull,
                               LongConsumer emitTicket) {
        dedup.clear();
        double ox = corridor.originX();
        double oz = corridor.originZ();
        double ux = corridor.dirX();
        double uz = corridor.dirZ();
        double px = -uz;
        double pz = ux;
        int startDist = Math.max(2, corridor.viewDistance() + 1);
        int endDist = startDist + corridor.lookaheadDepth() - 1;
        int halfW = corridor.halfWidth();
        int emitted = 0;

        // Walk nearest-ahead first and center-outward laterally so budget caps keep the core ray.
        for (int dist = startDist; dist <= endDist && emitted < budget; dist++) {
            double baseX = ox + ux * dist;
            double baseZ = oz + uz * dist;
            for (int step = 0; step <= halfW && emitted < budget; step++) {
                int maxSign = step == 0 ? 1 : 2;
                for (int s = 0; s < maxSign && emitted < budget; s++) {
                    int lat = s == 0 ? step : -step;
                    int cx = (int) Math.round(baseX + px * lat);
                    int cz = (int) Math.round(baseZ + pz * lat);
                    long packed = packChunkPos(cx, cz);
                    if (!dedup.add(packed)) {
                        continue;
                    }
                    if (isAlreadyFull != null && isAlreadyFull.test(packed)) {
                        continue;
                    }
                    emitTicket.accept(packed);
                    emitted++;
                }
            }
        }
        return emitted;
    }

    public static long packChunkPos(int cx, int cz) {
        return ((long) cx & 0xFFFFFFFFL) | (((long) cz & 0xFFFFFFFFL) << 32);
    }

    public void removePlayer(String worldId, int playerId) {
        if (worldId == null) {
            return;
        }
        WorldState world = worlds.get(worldId);
        if (world != null) {
            world.players.remove(playerId);
        }
    }

    public void unloadWorld(String worldId) {
        if (worldId != null) {
            worlds.remove(worldId);
        }
    }
}
