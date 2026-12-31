/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.perf;

import io.izzel.arclight.common.prts.support.PrtsPerfSampler;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Packet-only 3D hotspot overlay using vanilla {@link Display.BlockDisplay} glowing outlines and
 * see-through {@link Display.TextDisplay} labels. No entities are added to the world and no client
 * mod is required; markers are visible only to the requesting player and expire automatically.
 */
public final class PrtsPerfGlowOverlay {

    public static final int DEFAULT_RADIUS = 64;
    public static final int MIN_RADIUS = 16;
    public static final int MAX_RADIUS = 128;
    public static final int DURATION_SECONDS = 30;
    private static final int MAX_MARKERS_PER_PLAYER = 24;
    private static final int VIRTUAL_ID_BASE = 0x7E00_0000;
    private static final int VIRTUAL_ID_MASK = 0x00FF_FFFF;

    private static final AtomicInteger VIRTUAL_ID_SEQ = new AtomicInteger(1);
    private static final Map<UUID, PlayerOverlay> ACTIVE_OVERLAYS = new ConcurrentHashMap<>();
    private static int tickCounter;

    private record PlayerOverlay(String worldId, int[] entityIds, long expiresAtMs) {
    }

    private record MarkerSpec(int x, int y, int z, double primaryUs, double secondaryUs,
                              String labelName, String laneTag, boolean isEntityGroup,
                              double avgCount) {
    }

    private PrtsPerfGlowOverlay() {
    }

    /** Sends packet-only 3D glowing outlines and floating labels for nearby hotspots. */
    public static int showForPlayer(ServerPlayer player, PrtsPerfSampler.PerfSnapshot snapshot,
                                    boolean workerLane, int radius) {
        clearForPlayer(player);
        int clampedRadius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius));
        long maxDistSq = (long) clampedRadius * clampedRadius;
        ServerLevel level = player.serverLevel();
        String worldId = PrtsPerfSampler.worldIdOf(level);
        int px = player.getBlockX();
        int py = player.getBlockY();
        int pz = player.getBlockZ();
        int ticks = Math.max(1, snapshot.sampledTicks());

        List<MarkerSpec> candidates = new ArrayList<>();
        for (PrtsPerfSampler.BlockEntry be : snapshot.blocks()) {
            if (!worldId.equals(be.worldId())) {
                continue;
            }
            if (distSq(be.x() - px, be.y() - py, be.z() - pz) > maxDistSq) {
                continue;
            }
            double mainUs = be.mainUsPerTick(ticks);
            double workerUs = be.workerUsPerTick(ticks);
            double primary = workerLane ? workerUs : mainUs;
            double secondary = workerLane ? mainUs : workerUs;
            if (primary < 0.5 && secondary < 0.5) {
                continue;
            }
            String laneTag = be.mainNanos() >= be.workerNanos() ? "M" : "W";
            candidates.add(new MarkerSpec(be.x(), be.y(), be.z(), primary, secondary,
                shortTypeName(be.typeName()), laneTag, false, 1.0));
        }

        for (PrtsPerfSampler.EntityGroupEntry eg : snapshot.entityGroups()) {
            if (!worldId.equals(eg.worldId())) {
                continue;
            }
            if (distSq(eg.sampleX() - px, eg.sampleY() - py, eg.sampleZ() - pz) > maxDistSq) {
                continue;
            }
            double mainUs = eg.mainUsPerTick(ticks);
            double workerUs = eg.workerUsPerTick(ticks);
            double primary = workerLane ? workerUs : mainUs;
            double secondary = workerLane ? mainUs : workerUs;
            if (primary < 0.5 && secondary < 0.5) {
                continue;
            }
            String laneTag = eg.mainNanos() >= eg.workerNanos() ? "M" : "W";
            candidates.add(new MarkerSpec(eg.sampleX(), eg.sampleY(), eg.sampleZ(), primary, secondary,
                shortTypeName(eg.typeName()), laneTag, true, eg.avgCountPerTick(ticks)));
        }

        if (candidates.isEmpty()) {
            return 0;
        }
        candidates.sort(Comparator.comparingDouble(MarkerSpec::primaryUs).reversed());
        int count = Math.min(MAX_MARKERS_PER_PLAYER, candidates.size());
        int[] entityIds = new int[count * 2];
        int idIdx = 0;

        for (int i = 0; i < count; i++) {
            MarkerSpec m = candidates.get(i);
            int boxId = nextVirtualId();
            int textId = nextVirtualId();
            entityIds[idIdx++] = boxId;
            entityIds[idIdx++] = textId;
            sendBlockMarker(player, level, boxId, m);
            sendTextMarker(player, level, textId, m, workerLane);
        }

        long expiresAt = System.currentTimeMillis() + DURATION_SECONDS * 1000L;
        ACTIVE_OVERLAYS.put(player.getUUID(), new PlayerOverlay(worldId, entityIds, expiresAt));
        return count;
    }

    /** Clears all active packet-only markers for one player. */
    public static boolean clearForPlayer(ServerPlayer player) {
        PlayerOverlay prev = ACTIVE_OVERLAYS.remove(player.getUUID());
        if (prev == null) {
            return false;
        }
        try {
            player.connection.send(new ClientboundRemoveEntitiesPacket(prev.entityIds()));
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** Clears all active overlays across all players (called on server stop). */
    public static void clearAll() {
        ACTIVE_OVERLAYS.clear();
        tickCounter = 0;
    }

    /** Periodic maintenance called on server tick end to expire or clean up stale player overlays. */
    public static void onServerTick(MinecraftServer server) {
        if (ACTIVE_OVERLAYS.isEmpty()) {
            return;
        }
        if ((++tickCounter % 20) != 0) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, PlayerOverlay> entry : ACTIVE_OVERLAYS.entrySet()) {
            UUID uuid = entry.getKey();
            PlayerOverlay overlay = entry.getValue();
            ServerPlayer player = server != null ? server.getPlayerList().getPlayer(uuid) : null;
            if (player == null || player.hasDisconnected()) {
                ACTIVE_OVERLAYS.remove(uuid, overlay);
                continue;
            }
            String currentWorld = PrtsPerfSampler.worldIdOf(player.serverLevel());
            if (now >= overlay.expiresAtMs() || !overlay.worldId().equals(currentWorld)) {
                if (ACTIVE_OVERLAYS.remove(uuid, overlay)) {
                    try {
                        player.connection.send(new ClientboundRemoveEntitiesPacket(overlay.entityIds()));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static void sendBlockMarker(ServerPlayer player, ServerLevel level, int entityId,
                                        MarkerSpec m) {
        Display.BlockDisplay display = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
        display.setId(entityId);
        CompoundTag tag = new CompoundTag();
        CompoundTag blockState = new CompoundTag();
        blockState.putString("Name", glassBlockForCost(m.primaryUs()));
        tag.put(Display.BlockDisplay.TAG_BLOCK_STATE, blockState);
        tag.putInt(Display.TAG_GLOW_COLOR_OVERRIDE, glowRgbForCost(m.primaryUs()));
        tag.putFloat(Display.TAG_VIEW_RANGE, 2.0f);
        CompoundTag brightness = new CompoundTag();
        brightness.putInt("sky", 15);
        brightness.putInt("block", 15);
        tag.put(Display.TAG_BRIGHTNESS, brightness);
        tag.put(Display.TAG_TRANSFORMATION, buildTransform(-0.01f, -0.01f, -0.01f, 1.02f));
        display.load(tag);
        display.setPos(m.x(), m.y(), m.z());
        display.setGlowingTag(true);

        player.connection.send(new ClientboundAddEntityPacket(
            entityId, display.getUUID(), m.x(), m.y(), m.z(), 0f, 0f,
            EntityType.BLOCK_DISPLAY, 0, Vec3.ZERO, 0.0));
        List<SynchedEntityData.DataValue<?>> data = display.getEntityData().getNonDefaultValues();
        if (data != null && !data.isEmpty()) {
            player.connection.send(new ClientboundSetEntityDataPacket(entityId, data));
        }
    }

    private static void sendTextMarker(ServerPlayer player, ServerLevel level, int entityId,
                                       MarkerSpec m, boolean workerLane) {
        Display.TextDisplay display = new Display.TextDisplay(EntityType.TEXT_DISPLAY, level);
        display.setId(entityId);
        String color = colorCodeForCost(m.primaryUs());
        String countSuffix = m.isEntityGroup()
            ? String.format(" §7x%.0f", Math.max(1.0, m.avgCount())) : "";
        String laneLabel = workerLane ? "W" : m.laneTag();
        String textStr = String.format("%s%.1f μs/t §7[%s]\n§f%s%s",
            color, m.primaryUs(), laneLabel, m.labelName(), countSuffix);
        Component textComponent = Component.literal(textStr);

        CompoundTag tag = new CompoundTag();
        tag.putString(Display.TextDisplay.TAG_TEXT,
            Component.Serializer.toJson(textComponent, level.registryAccess()));
        tag.putString(Display.TAG_BILLBOARD, "center");
        tag.putBoolean("see_through", true);
        tag.putBoolean("shadow", true);
        tag.putInt("background", 0xA0000000);
        tag.putInt("line_width", 260);
        tag.putFloat(Display.TAG_VIEW_RANGE, 1.5f);
        CompoundTag brightness = new CompoundTag();
        brightness.putInt("sky", 15);
        brightness.putInt("block", 15);
        tag.put(Display.TAG_BRIGHTNESS, brightness);
        tag.put(Display.TAG_TRANSFORMATION, buildTransform(0f, 0f, 0f, 0.85f));
        display.load(tag);
        double tx = m.x() + 0.5;
        double ty = m.y() + 1.25;
        double tz = m.z() + 0.5;
        display.setPos(tx, ty, tz);

        player.connection.send(new ClientboundAddEntityPacket(
            entityId, display.getUUID(), tx, ty, tz, 0f, 0f,
            EntityType.TEXT_DISPLAY, 0, Vec3.ZERO, 0.0));
        List<SynchedEntityData.DataValue<?>> data = display.getEntityData().getNonDefaultValues();
        if (data != null && !data.isEmpty()) {
            player.connection.send(new ClientboundSetEntityDataPacket(entityId, data));
        }
    }

    private static CompoundTag buildTransform(float tx, float ty, float tz, float scale) {
        CompoundTag transform = new CompoundTag();
        transform.put("translation", floatList(tx, ty, tz));
        transform.put("scale", floatList(scale, scale, scale));
        transform.put("left_rotation", floatList(0f, 0f, 0f, 1f));
        transform.put("right_rotation", floatList(0f, 0f, 0f, 1f));
        return transform;
    }

    private static ListTag floatList(float... values) {
        ListTag list = new ListTag();
        for (float v : values) {
            list.add(FloatTag.valueOf(v));
        }
        return list;
    }

    private static int nextVirtualId() {
        return VIRTUAL_ID_BASE | (VIRTUAL_ID_SEQ.getAndIncrement() & VIRTUAL_ID_MASK);
    }

    private static long distSq(int dx, int dy, int dz) {
        return (long) dx * dx + (long) dy * dy + (long) dz * dz;
    }

    static String glassBlockForCost(double usPerTick) {
        if (usPerTick >= 250.0) {
            return "minecraft:red_stained_glass";
        }
        if (usPerTick >= 80.0) {
            return "minecraft:orange_stained_glass";
        }
        if (usPerTick >= 20.0) {
            return "minecraft:yellow_stained_glass";
        }
        return "minecraft:lime_stained_glass";
    }

    static int glowRgbForCost(double usPerTick) {
        if (usPerTick >= 250.0) {
            return 0xFF3333;
        }
        if (usPerTick >= 80.0) {
            return 0xFF8800;
        }
        if (usPerTick >= 20.0) {
            return 0xFFEE33;
        }
        return 0x44FF44;
    }

    static String colorCodeForCost(double usPerTick) {
        if (usPerTick >= 250.0) {
            return "§c";
        }
        if (usPerTick >= 80.0) {
            return "§6";
        }
        if (usPerTick >= 20.0) {
            return "§e";
        }
        return "§a";
    }

    static String shortTypeName(String full) {
        if (full == null || full.isEmpty()) {
            return "unknown";
        }
        int colon = full.indexOf(':');
        if (colon >= 0 && colon + 1 < full.length()) {
            return full.substring(colon + 1);
        }
        return full;
    }
}
