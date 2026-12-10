/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.timings;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TimingHistory {
    public static long lastMinuteTime = 0;
    public static long timedTicks = 0;
    public static long playerTicks = 0;
    public static long entityTicks = 0;
    public static long tileEntityTicks = 0;
    public static long activatedEntityTicks = 0;
    static java.util.Map<java.lang.String, java.lang.Integer> worldMap = null;
    final java.util.Set<org.bukkit.Material> tileEntityTypeSet = null;
    final java.util.Set<org.bukkit.entity.EntityType> entityTypeSet = null;

    TimingHistory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static void resetTicks(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    java.lang.Object export() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static class MinuteReport {
        final long time = 0;
        final co.aikar.timings.TimingHistory.TicksRecord ticksRecord = null;
        final co.aikar.timings.TimingHistory.PingRecord pingRecord = null;
        final co.aikar.timings.TimingData fst = null;
        final double tps = 0;
        final double usedMemory = 0;
        final double freeMemory = 0;
        final double loadAvg = 0;

        MinuteReport() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        java.util.List<java.lang.Object> export() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    private static class TicksRecord {
        final long timed = 0;
        final long player = 0;
        final long entity = 0;
        final long tileEntity = 0;
        final long activatedEntity = 0;

        TicksRecord() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    private static class Counter {

        private Counter() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int increment() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int count() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    private static class PingRecord {
        final double avg = 0;

        PingRecord() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    static class RegionData {
        final co.aikar.timings.TimingHistory.RegionData.RegionId regionId = null;
        static com.google.common.base.Function<co.aikar.timings.TimingHistory.RegionData.RegionId, co.aikar.timings.TimingHistory.RegionData> LOADER = null;
        final java.util.Map<org.bukkit.entity.EntityType, co.aikar.timings.TimingHistory.Counter> entityCounts = null;
        final java.util.Map<org.bukkit.Material, co.aikar.timings.TimingHistory.Counter> tileEntityCounts = null;

        RegionData(co.aikar.timings.TimingHistory.RegionData.RegionId arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean equals(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int hashCode() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        static class RegionId {
            final int x = 0;
            final int z = 0;
            final long regionId = 0;

            RegionId(int arg0, int arg1) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public boolean equals(java.lang.Object arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public int hashCode() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }
        }
    }
}
