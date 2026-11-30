/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.commit.EffectStore;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** The single effect line of one owner entity tick: the identity, the terminal and the field names
 * that really changed. The line is bounded so the reservation made before the body always covers
 * the terminal written after it. */
final class EntityEffectPayload {

    static final int CHANGED_LIMIT = 240;
    private static final String UUID_SLOT = "00000000-0000-0000-0000-000000000000";
    private static final String PREFIX = "entity-state=";
    /** The one-field suffix a terminal row uses to carry the point-of-interest capacity prefixes it
     * really observed. It stays inside the same row, so the declared field name does not change. */
    private static final String POI_MARKER = ";poi=";
    /** Fixed numeric width of one prefix token: five longs in hex, one int, one flag and separators.
     * The reservation sequence is one of the longs, so two real mutations with identical capacity
     * values still carry distinct, self-contained tokens without any dedupe. */
    private static final int POI_TOKEN_NUMERIC_BYTES = 99;
    private static final String DUMP_PROPERTY = "arclight.prts.diag.effectDump";
    private static final int DUMP_LIMIT = parseDumpLimit(System.getProperty(DUMP_PROPERTY, ""));
    private static final AtomicInteger DUMPED = new AtomicInteger();
    private static int dumpTestLimit = -1;

    private EntityEffectPayload() {
    }

    /** The one row a controlled owner write declares before its body reports: fixed content, so it is
     * built once instead of once per row. */
    private static final String PLACEHOLDER =
        PREFIX + UUID_SLOT + ";result=PUBLISHED;changed=" + "x".repeat(CHANGED_LIMIT);

    static String placeholder() {
        return PLACEHOLDER;
    }

    static String row(UUID uuid, String result, String changed) {
        return row(uuid, result, changed, List.of());
    }

    static String row(UUID uuid, String result, String changed, List<String> poiPrefixes) {
        String fields = changed == null || changed.isBlank() ? "unverified" : changed;
        if (fields.length() > CHANGED_LIMIT) {
            fields = fields.substring(0, CHANGED_LIMIT);
        }
        String base = PREFIX + uuid + ";result=" + result + ";changed=" + fields;
        if (poiPrefixes == null || poiPrefixes.isEmpty()) {
            return base;
        }
        return base + POI_MARKER + String.join(",", poiPrefixes);
    }

    private static int parseDumpLimit(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    static void setDumpLimitForTest(int limit) {
        dumpTestLimit = limit;
    }

    static void resetDumpForTest() {
        dumpTestLimit = -1;
        DUMPED.set(0);
    }

    static int dumpedForTest() {
        return DUMPED.get();
    }

    /** Diagnostic only: at most the configured number of effect lines reach stdout. The limit is
     * read once at class initialization; absent/invalid/zero keeps the shipped path silent. */
    static void dump(long effectRef, long tick, String content) {
        int limit = dumpTestLimit >= 0 ? dumpTestLimit : DUMP_LIMIT;
        if (limit <= 0) {
            return;
        }
        int slot;
        do {
            slot = DUMPED.get();
            if (slot >= limit) {
                return;
            }
        } while (!DUMPED.compareAndSet(slot, slot + 1));
        System.out.println("[PRTS] effect.dump|tick=" + tick + "|ref=" + effectRef
            + "|content=" + (content == null ? "" : content));
    }

    /** The state fields every admitted mob type shares; a type slice extends this instead of
     * copying the entity/pose/activity reads into its own capture. */
    record MobState(double x, double y, double z, double motionX, double motionY, double motionZ,
                    double health, String pose, String activity) {
    }

    static MobState captureMob(Mob mob) {
        var brain = mob.getBrain();
        return new MobState(mob.getX(), mob.getY(), mob.getZ(),
            mob.getDeltaMovement().x, mob.getDeltaMovement().y, mob.getDeltaMovement().z,
            mob.getHealth(), mob.getPose().name(),
            brain == null ? "none"
                : brain.getActiveNonCoreActivity().map(activity -> activity.getName()).orElse("none"));
    }

    /** The effect line of one admitted non-villager mob: only the fields every mob shares; the
     * villager-only columns stay at their neutral values so no false change is reported. */
    static Snapshot captureShared(Mob mob) {
        MobState common = captureMob(mob);
        return new Snapshot(common.x(), common.y(), common.z(), common.motionX(), common.motionY(),
            common.motionZ(), common.health(), 0, "", common.pose(), common.activity(),
            "none", 0, "none", "none");
    }

    static Snapshot capture(Villager villager) {
        MobState common = captureMob(villager);
        var inventory = villager.getInventory();
        StringBuilder items = new StringBuilder();
        int itemCount = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                itemCount += stack.getCount();
            }
            items.append(stack.isEmpty() ? "-" : stack.getItem() + "x" + stack.getCount()).append(';');
        }
        GlobalPos job = villager.getBrain().getMemory(MemoryModuleType.JOB_SITE).orElse(null);
        GlobalPos home = villager.getBrain().getMemory(MemoryModuleType.HOME).orElse(null);
        return new Snapshot(common.x(), common.y(), common.z(), common.motionX(), common.motionY(),
            common.motionZ(), common.health(), itemCount, items.toString(), common.pose(),
            common.activity(), villager.getVillagerData().getProfession().toString(),
            villager.getVillagerXp(), globalPos(job), globalPos(home));
    }

    static String changedValues(Snapshot before, Snapshot after) {
        List<String> changed = new ArrayList<>();
        if (Double.compare(before.x, after.x) != 0 || Double.compare(before.y, after.y) != 0
            || Double.compare(before.z, after.z) != 0) {
            changed.add("pos=" + delta(before.x, after.x) + "," + delta(before.y, after.y)
                + "," + delta(before.z, after.z));
        }
        if (Double.compare(before.motionX, after.motionX) != 0
            || Double.compare(before.motionY, after.motionY) != 0
            || Double.compare(before.motionZ, after.motionZ) != 0) {
            changed.add("motion=" + delta(before.motionX, after.motionX) + ","
                + delta(before.motionY, after.motionY) + ","
                + delta(before.motionZ, after.motionZ));
        }
        if (Double.compare(before.health, after.health) != 0) {
            changed.add("health=" + number(before.health) + "->" + number(after.health));
        }
        if (before.inventoryCount != after.inventoryCount
            || !before.inventory.equals(after.inventory)) {
            changed.add("inventory=" + before.inventoryCount + "->" + after.inventoryCount);
        }
        if (!before.pose.equals(after.pose)) {
            changed.add("pose=" + before.pose + "->" + after.pose);
        }
        if (!before.activity.equals(after.activity)) {
            changed.add("activity=" + before.activity + "->" + after.activity);
        }
        if (!before.profession.equals(after.profession)) {
            changed.add("profession=" + before.profession + "->" + after.profession);
        }
        if (before.xp != after.xp) {
            changed.add("xp=" + before.xp + "->" + after.xp);
        }
        if (!before.jobSite.equals(after.jobSite)) {
            changed.add("brain_job_site=" + before.jobSite + "->" + after.jobSite);
        }
        if (!before.home.equals(after.home)) {
            changed.add("brain_home=" + before.home + "->" + after.home);
        }
        return changed.isEmpty() ? "none" : String.join(",", changed);
    }

    private static String delta(double before, double after) {
        return String.format(Locale.ROOT, "%+.3f", after - before);
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String globalPos(GlobalPos pos) {
        if (pos == null) {
            return "none";
        }
        return pos.dimension().location() + "@" + pos.pos().getX() + ","
            + pos.pos().getY() + "," + pos.pos().getZ();
    }

    record Snapshot(double x, double y, double z, double motionX, double motionY, double motionZ,
                    double health, int inventoryCount, String inventory, String pose, String activity,
                    String profession, int xp, String jobSite, String home) {
    }

    /**
     * The per-execution collector of the point-of-interest capacity prefixes the body really reached.
     * The coordinator pre-binds it, before the body runs, to the exact effect slot of the ticket; a
     * mutation then grows that slot through the store's own short synchronized reserve, never through
     * a lane hop and never by parking on a future. A worker only touches the store's capacity ledger
     * under that monitor and never edits a reservation phase. The row itself is built after the body,
     * so every recorded prefix rides the same terminal row and is logged exactly once.
     */
    static final class PoiCapacityPrefixes {

        private static final ThreadLocal<Collector> ACTIVE = new ThreadLocal<>();

        private PoiCapacityPrefixes() {
        }

        /** Reserves the bounded suffix room one mutation needs before its effect. A host path with no
         * owner body gets the no-op handle; an owner body without its bound collector, or a slot with
         * no room, gets {@code null} so the mutation cannot run and is never silently dropped. */
        static ServerThreadOwnerPhase.PoiCapacityBridge.Reservation preReserve(String worldId,
                long worldIncarnation, long blockPos, long generation) {
            Collector collector = ACTIVE.get();
            if (collector == null) {
                if (OwnerBodyMarker.active()) {
                    return null;
                }
                return ServerThreadOwnerPhase.PoiCapacityBridge.Reservation.NOOP;
            }
            return collector.reserve(worldId, worldIncarnation, blockPos, generation);
        }

        /** Fills the reservation behind one handle; a no-op handle, a handle of another collector or
         * an already-used handle records nothing. */
        static boolean record(ServerThreadOwnerPhase.PoiCapacityBridge.Reservation reservation,
                              long knownRevision, int lastFreeTickets, boolean capacityKnown) {
            Collector collector = ACTIVE.get();
            if (collector == null || reservation == null
                || reservation == ServerThreadOwnerPhase.PoiCapacityBridge.Reservation.NOOP) {
                return false;
            }
            return collector.record(reservation, knownRevision, lastFreeTickets, capacityKnown);
        }

        static Collector activate(Collector collector) {
            Collector previous = ACTIVE.get();
            ACTIVE.set(collector);
            return previous;
        }

        static void restore(Collector previous) {
            if (previous == null) {
                ACTIVE.remove();
            } else {
                ACTIVE.set(previous);
            }
        }

        private static long tokenMaxBytes(String worldId) {
            // The world id is hex-encoded one byte to two characters, so its width is exactly twice
            // its UTF-8 byte length and contains none of the token's own delimiters.
            return 2L * utf8(worldId == null ? "" : worldId) + POI_TOKEN_NUMERIC_BYTES;
        }

        private static String token(String worldId, long worldIncarnation, long blockPos,
                                    long generation, long knownRevision, int lastFreeTickets,
                                    boolean capacityKnown, long sequence) {
            return hex(worldId == null ? "" : worldId) + '@' + Long.toHexString(worldIncarnation)
                + ':' + Long.toHexString(blockPos) + ':' + Long.toHexString(generation) + ':'
                + Long.toHexString(knownRevision) + ':' + lastFreeTickets + ':'
                + (capacityKnown ? '1' : '0') + ':' + Long.toHexString(sequence);
        }

        /** Lower-case hex of the world id's UTF-8 bytes: unambiguous, delimiter-free and long
         * enough to round-trip the exact world name. */
        private static String hex(String text) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                out.append(Character.forDigit((value >> 4) & 0xf, 16));
                out.append(Character.forDigit(value & 0xf, 16));
            }
            return out.toString();
        }

        private static long utf8(String text) {
            long bytes = 0L;
            for (int index = 0; index < text.length(); index++) {
                char value = text.charAt(index);
                if (value < 0x80) {
                    bytes += 1L;
                } else if (value < 0x800) {
                    bytes += 2L;
                } else if (Character.isHighSurrogate(value) && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                    bytes += 4L;
                    index++;
                } else if (Character.isSurrogate(value)) {
                    bytes += 1L;
                } else {
                    bytes += 3L;
                }
            }
            return bytes;
        }

        /** The budget, the reservation sequence and the recorded tokens of one execution. The store
         * slot is the only budget: the collector holds no count cap of its own. */
        static final class Collector {

            private EffectStore store;
            private EffectStore.CapacitySlot slot;
            private String ticketWorldId;
            private long ticketWorldIncarnation;
            private long sequence;
            private final List<String> tokenList = new ArrayList<>();

            /** Binds the exact effect slot and the exact ticket world of this execution. */
            void bind(EffectStore store, EffectStore.CapacitySlot slot, String ticketWorldId,
                      long ticketWorldIncarnation) {
                this.store = store;
                this.slot = slot;
                this.ticketWorldId = ticketWorldId;
                this.ticketWorldIncarnation = ticketWorldIncarnation;
            }

            boolean bound() {
                return store != null && slot != null && ticketWorldId != null;
            }

            ServerThreadOwnerPhase.PoiCapacityBridge.Reservation reserve(String worldId,
                    long worldIncarnation, long blockPos, long generation) {
                // A prefix must name the ticket's own world and incarnation; a cross-world or
                // unbound identity is refused before the effect instead of growing another world's
                // record into this ticket.
                if (!bound() || worldId == null || !worldId.equals(ticketWorldId)
                    || worldIncarnation <= 0L || generation <= 0L
                    || ticketWorldIncarnation <= 0L || worldIncarnation != ticketWorldIncarnation) {
                    return null;
                }
                long id;
                try {
                    id = Math.incrementExact(sequence);
                } catch (ArithmeticException overflow) {
                    return null;
                }
                sequence = id;
                long tokenMax = tokenMaxBytes(worldId);
                // The first token also pays the ";poi=" marker; every later token pays its comma.
                long need = tokenMax + (tokenList.isEmpty() ? POI_MARKER.length() : 1L);
                if (need > Integer.MAX_VALUE
                    || !store.reserveAdditionalCapacity(slot, 0, (int) need)) {
                    return null;
                }
                return new ServerThreadOwnerPhase.PoiCapacityBridge.Reservation(this, id, worldId,
                    worldIncarnation, blockPos, generation);
            }

            boolean record(ServerThreadOwnerPhase.PoiCapacityBridge.Reservation reservation,
                           long knownRevision, int lastFreeTickets, boolean capacityKnown) {
                if (reservation.owner != this || reservation.used
                    || !store.holdsCapacitySlot(slot)) {
                    return false;
                }
                reservation.used = true;
                tokenList.add(token(reservation.worldId, reservation.worldIncarnation,
                    reservation.blockPos, reservation.generation, knownRevision, lastFreeTickets,
                    capacityKnown, reservation.sequence));
                return true;
            }

            boolean isEmpty() {
                return tokenList.isEmpty();
            }

            List<String> tokens() {
                return List.copyOf(tokenList);
            }
        }
    }
}