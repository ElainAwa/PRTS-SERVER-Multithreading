/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-player chunk velocity vectors across worlds to prioritize forward-corridor chunk
 * generation and packet sending ahead of fast-moving players while de-prioritizing chunks behind
 * them. Falls back to exact radial distance when players are stationary or moving slowly.
 */
public final class PlayerFlightPredictor {

    private static final double MIN_DIRECTIONAL_SPEED = 0.05;
    private static final double FAST_FLIGHT_SPEED = 0.12;
    private static final double MAX_TELEPORT_SPEED = 16.0;
    private static final long STALE_TICKS = 100L;
    private static final double EMA_PREV = 0.6;
    private static final double EMA_CURR = 0.4;
    private static final double FAST_TRAILING_PENALTY = 32_000.0;

    /** Snapshot of a fast-moving player's projected forward corridor. */
    public record FlightCorridor(
            double originX,
            double originZ,
            double dirX,
            double dirZ,
            double speed,
            int viewDistance,
            int lookaheadDepth,
            int halfWidth) {
    }

    private record Trajectory(
            int playerId,
            double x,
            double z,
            double vx,
            double vz,
            double speed,
            int viewDistance,
            long lastTick) {
    }

    private static final class WorldState {
        final ConcurrentHashMap<Integer, Trajectory> tracks = new ConcurrentHashMap<>();
        volatile Trajectory[] snapshot = new Trajectory[0];
        volatile boolean hasFastFlight;

        void rebuildSnapshot(long currentTick) {
            boolean pruned = false;
            for (var it = tracks.values().iterator(); it.hasNext(); ) {
                Trajectory t = it.next();
                if (currentTick - t.lastTick > STALE_TICKS) {
                    it.remove();
                    pruned = true;
                }
            }
            Trajectory[] next;
            if (pruned || tracks.size() != snapshot.length) {
                next = tracks.values().toArray(new Trajectory[0]);
            } else {
                next = new Trajectory[tracks.size()];
                int i = 0;
                for (Trajectory t : tracks.values()) {
                    if (i < next.length) {
                        next[i++] = t;
                    }
                }
                if (i != next.length) {
                    next = tracks.values().toArray(new Trajectory[0]);
                }
            }
            boolean fast = false;
            for (int i = 0; i < next.length; i++) {
                if (next[i].speed > FAST_FLIGHT_SPEED) {
                    fast = true;
                    break;
                }
            }
            this.snapshot = next;
            this.hasFastFlight = fast;
        }
    }

    private static final PlayerFlightPredictor INSTANCE = new PlayerFlightPredictor();

    private final ConcurrentHashMap<String, WorldState> worlds = new ConcurrentHashMap<>();

    private PlayerFlightPredictor() {
    }

    public static PlayerFlightPredictor instance() {
        return INSTANCE;
    }

    /** Updates one player's smoothed chunk velocity in the given world. */
    public void updatePlayer(String worldId, int playerId, double chunkX, double chunkZ,
                             int viewDistance, long gameTick) {
        if (worldId == null) {
            return;
        }
        WorldState state = worlds.computeIfAbsent(worldId, ignored -> new WorldState());
        Trajectory prev = state.tracks.get(playerId);
        double vx = 0.0;
        double vz = 0.0;
        if (prev != null) {
            long dt = gameTick - prev.lastTick;
            if (dt <= 0L) {
                vx = prev.vx;
                vz = prev.vz;
            } else if (dt <= 20L) {
                double dx = chunkX - prev.x;
                double dz = chunkZ - prev.z;
                double dist = Math.hypot(dx, dz);
                if (dist <= MAX_TELEPORT_SPEED * dt) {
                    double ivx = dx / dt;
                    double ivz = dz / dt;
                    vx = prev.vx * EMA_PREV + ivx * EMA_CURR;
                    vz = prev.vz * EMA_PREV + ivz * EMA_CURR;
                }
            }
        }
        double speed = Math.hypot(vx, vz);
        if (speed < 1.0e-4) {
            vx = 0.0;
            vz = 0.0;
            speed = 0.0;
        }
        int vd = Math.max(2, viewDistance);
        state.tracks.put(playerId, new Trajectory(playerId, chunkX, chunkZ, vx, vz, speed, vd, gameTick));
        state.rebuildSnapshot(gameTick);
    }

    /** Removes a disconnected or dimension-changed player from the world predictor. */
    public void removePlayer(String worldId, int playerId) {
        if (worldId == null) {
            return;
        }
        WorldState state = worlds.get(worldId);
        if (state != null && state.tracks.remove(playerId) != null) {
            Trajectory[] next = state.tracks.values().toArray(new Trajectory[0]);
            boolean fast = false;
            for (int i = 0; i < next.length; i++) {
                if (next[i].speed > FAST_FLIGHT_SPEED) {
                    fast = true;
                    break;
                }
            }
            state.snapshot = next;
            state.hasFastFlight = fast;
        }
    }

    /** Clears all trajectories when a world unloads. */
    public void unloadWorld(String worldId) {
        if (worldId != null) {
            worlds.remove(worldId);
        }
    }

    /** Returns the player's current smoothed speed in chunks per tick, or 0 if untracked. */
    public double speedForPlayer(String worldId, int playerId) {
        if (worldId == null) {
            return 0.0;
        }
        WorldState state = worlds.get(worldId);
        if (state == null) {
            return 0.0;
        }
        Trajectory t = state.tracks.get(playerId);
        return t == null ? 0.0 : t.speed;
    }

    /** Returns the forward lookahead corridor for a fast-moving player, or null if below threshold. */
    public FlightCorridor corridorForPlayer(String worldId, int playerId) {
        if (worldId == null) {
            return null;
        }
        WorldState state = worlds.get(worldId);
        if (state == null) {
            return null;
        }
        Trajectory t = state.tracks.get(playerId);
        if (t == null || t.speed <= FAST_FLIGHT_SPEED) {
            return null;
        }
        double inv = 1.0 / t.speed;
        int maxDepth = Math.min(20, Math.max(8, t.viewDistance / 2));
        int desired = (int) Math.ceil(t.speed * 20.0 * 2.5);
        int depth = Math.max(6, Math.min(maxDepth, desired));
        return new FlightCorridor(t.x, t.z, t.vx * inv, t.vz * inv, t.speed, t.viewDistance, depth, 4);
    }

    /** Returns true when at least one player in the world is currently in fast directional flight. */
    public boolean hasFastFlight(String worldId) {
        if (worldId == null) {
            return false;
        }
        WorldState state = worlds.get(worldId);
        return state != null && state.hasFastFlight;
    }

    /**
     * Scores a candidate chunk for ticket admission under fast flight (lower = admit first).
     * Prioritizes a 15-chunk-wide forward corridor so high-speed flight over heavy terrain never
     * wastes CPU starting doomed trailing or far-wing chunks that unload before completing.
     */
    public int scoreAdmissionForWorld(String worldId, int chunkX, int chunkZ) {
        if (worldId == null) {
            return 0;
        }
        WorldState state = worlds.get(worldId);
        if (state == null) {
            return 0;
        }
        Trajectory[] snap = state.snapshot;
        if (snap.length == 0) {
            return 0;
        }
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < snap.length; i++) {
            int s = scoreAdmissionTrajectory(snap[i], chunkX, chunkZ);
            if (s < best) {
                best = s;
            }
        }
        return best;
    }

    static int scoreAdmissionTrajectory(Trajectory t, int chunkX, int chunkZ) {
        double rx = chunkX - t.x;
        double rz = chunkZ - t.z;
        double distSq = rx * rx + rz * rz;
        if (t.speed <= FAST_FLIGHT_SPEED) {
            return clampScore(distSq * 16.0);
        }
        if (distSq <= 9.0) {
            return clampScore(distSq * 4.0);
        }
        double invSpeed = 1.0 / t.speed;
        double ux = t.vx * invSpeed;
        double uz = t.vz * invSpeed;
        double along = rx * ux + rz * uz;
        double perp = -rx * uz + rz * ux;
        if (along >= -1.0) {
            // Layered water-filling corridor: Tier 1 (9 chunks wide, ~56 chunks/s at 100 b/s)
            // stays strictly below heavy-modded 32-core capacity so the wavefront surges far ahead
            // to +VD instead of stalling at the player's nose; spare capacity fills Tier 2 and 3.
            double absPerp = Math.abs(perp);
            if (absPerp <= 4.0) {
                return clampScore(36.0 + along * along * 6.0 + perp * perp * 24.0);
            }
            if (absPerp <= 9.0) {
                return clampScore(50_000.0 + along * along * 6.0 + perp * perp * 18.0);
            }
            return clampScore(150_000.0 + distSq * 16.0);
        }
        return clampScore(500_000.0 + distSq * 16.0);
    }

    /** Returns the number of currently tracked players in the given world. */
    public int trackedPlayerCount(String worldId) {
        if (worldId == null) {
            return 0;
        }
        WorldState state = worlds.get(worldId);
        return state == null ? 0 : state.snapshot.length;
    }

    /**
     * Scores one chunk for a specific player (lower score = higher priority). When moving fast,
     * chunks in the forward corridor are prioritized ahead of side and trailing chunks.
     */
    public int scoreForPlayer(String worldId, int playerId, int fallbackCenterX, int fallbackCenterZ,
                              int chunkX, int chunkZ) {
        if (worldId != null) {
            WorldState state = worlds.get(worldId);
            if (state != null) {
                Trajectory t = state.tracks.get(playerId);
                if (t != null) {
                    return scoreTrajectory(t, chunkX, chunkZ);
                }
            }
        }
        int dx = chunkX - fallbackCenterX;
        int dz = chunkZ - fallbackCenterZ;
        return (dx * dx + dz * dz) * 16;
    }

    /**
     * Computes the minimum directional priority score for a chunk across all active players in a
     * world (lower score = higher priority). Returns 0 when no player trajectories are present.
     */
    public int scoreForWorld(String worldId, int chunkX, int chunkZ) {
        if (worldId == null) {
            return 0;
        }
        WorldState state = worlds.get(worldId);
        if (state == null) {
            return 0;
        }
        Trajectory[] snap = state.snapshot;
        if (snap.length == 0) {
            return 0;
        }
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < snap.length; i++) {
            int s = scoreTrajectory(snap[i], chunkX, chunkZ);
            if (s < best) {
                best = s;
            }
        }
        return best;
    }

    static int scoreTrajectory(Trajectory t, int chunkX, int chunkZ) {
        double rx = chunkX - t.x;
        double rz = chunkZ - t.z;
        double distSq = rx * rx + rz * rz;
        if (t.speed <= MIN_DIRECTIONAL_SPEED) {
            return clampScore(distSq * 16.0);
        }
        // Keep the immediate 3x3 neighborhood around the player at top priority so the player
        // never stands over unloaded terrain.
        if (distSq <= 9.0) {
            return clampScore(distSq * 4.0);
        }
        double invSpeed = 1.0 / t.speed;
        double ux = t.vx * invSpeed;
        double uz = t.vz * invSpeed;
        double along = rx * ux + rz * uz;
        double perp = -rx * uz + rz * ux;
        if (t.speed > FAST_FLIGHT_SPEED) {
            // Stay well below the 1,000,000 stage-first band so in-flight high stages always finish,
            // keeping a smooth wide forward ellipse and suppressing new trailing work behind
            // a fast-flying player that would unload before completing.
            if (along >= -1.0) {
                double eff = along * along * 0.55 + perp * perp * 1.15;
                return clampScore(36.0 + eff * 16.0);
            }
            double eff = distSq * 1.8 + (-along) * 8.0;
            return clampScore(250_000.0 + eff * 16.0);
        }
        if (along >= 0.0) {
            double eff = along * along * 0.65 + perp * perp * 1.10;
            return clampScore(36.0 + eff * 16.0);
        }
        double eff = distSq * 1.8 + (-along) * 8.0;
        return clampScore(36.0 + eff * 16.0);
    }

    private static int clampScore(double raw) {
        if (raw <= 0.0) {
            return 0;
        }
        if (raw >= 500_000_000.0) {
            return 500_000_000;
        }
        return (int) Math.round(raw);
    }
}
