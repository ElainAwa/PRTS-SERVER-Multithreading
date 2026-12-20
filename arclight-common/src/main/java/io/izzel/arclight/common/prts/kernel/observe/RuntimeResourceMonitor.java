/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.observe;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight, non-blocking CPU, per-core, and per-thread utilization sampler for {@code /prts status}.
 *
 * <p>Uses {@link ThreadGroup#enumerate} plus {@link ThreadMXBean#getThreadCpuTime(long)} (no stack
 * walks or safepoints) and reads Linux {@code /proc/stat} for per-core utilization, falling back to
 * {@code OperatingSystemMXBean} on non-Linux hosts. Samples at most once every two seconds.
 */
public final class RuntimeResourceMonitor {

    private static final Path PROC_STAT = Path.of("/proc/stat");
    private static final long MIN_INTERVAL_NANOS = 2_000_000_000L;
    private static final long MANUAL_MIN_INTERVAL_NANOS = 250_000_000L;
    private static final int TOP_THREADS_LIMIT = 5;
    private static final int CORES_PER_LINE = 8;
    private static final int FULL_CORES_INLINE_MAX = 16;
    private static final int TOP_CORES_LIMIT = 8;

    private static final Object LOCK = new Object();
    private static final ThreadMXBean THREAD_MX = ManagementFactory.getThreadMXBean();
    private static final boolean CPU_TIME_SUPPORTED = initCpuTime();

    private static int tickDivider;
    private static long lastSampleNanos;
    private static Map<Long, Long> prevThreadCpu = Map.of();
    private static long[] prevTotalCpu;
    private static Map<Integer, long[]> prevCoreCpu = Map.of();
    private static volatile Snapshot latest;

    /** One aggregated thread-group usage entry. */
    public record GroupUsage(String name, double cpuPercent, int threadCount) {
    }

    /** One individual busy thread entry. */
    public record ThreadUsage(String name, double cpuPercent) {
    }

    /** Immutable point-in-time CPU and thread snapshot computed across the latest sampling interval. */
    public record Snapshot(boolean ready, int availableCores, double processCpuPercent,
                           double systemCpuPercent, double[] perCorePercent,
                           List<GroupUsage> groups, List<ThreadUsage> topThreads,
                           List<ThreadUsage> prtsWorkers, int totalThreads) {
    }

    private RuntimeResourceMonitor() {
    }

    private static boolean initCpuTime() {
        try {
            if (THREAD_MX.isThreadCpuTimeSupported()) {
                if (!THREAD_MX.isThreadCpuTimeEnabled()) {
                    THREAD_MX.setThreadCpuTimeEnabled(true);
                }
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Called once per server tick; triggers a lightweight sample roughly once every two seconds. */
    public static void onServerTick() {
        if ((++tickDivider & 31) != 0) {
            return;
        }
        sample(MIN_INTERVAL_NANOS);
    }

    /** Takes a fresh sample if at least 250 ms have elapsed since the previous one, then returns the latest snapshot. */
    public static Snapshot snapshot() {
        sample(MANUAL_MIN_INTERVAL_NANOS);
        Snapshot current = latest;
        if (current != null) {
            return current;
        }
        int cores = Runtime.getRuntime().availableProcessors();
        return new Snapshot(false, cores, -1.0, -1.0, new double[0], List.of(), List.of(),
            List.of(), Thread.activeCount());
    }

    private static final String TAG = "§b[PRTS]§r ";

    /** Renders concise color-coded CPU, thread-group, top-thread, and per-core usage lines. */
    public static List<String> formatLines(Snapshot snap) {
        List<String> lines = new ArrayList<>();
        if (!snap.ready()) {
            lines.add(TAG + "§7CPU: §eCollecting initial sample §7(" + snap.availableCores()
                + " cores, " + snap.totalThreads() + " threads) - run again in 2s");
            return lines;
        }
        String procStr = snap.processCpuPercent() >= 0.0
            ? String.format(Locale.ROOT, "§f%.1f%% §7(§e%.2f §7/ %d cores)",
                snap.processCpuPercent(), snap.processCpuPercent() / 100.0, snap.availableCores())
            : "§8n/a";
        String sysStr = snap.systemCpuPercent() >= 0.0
            ? loadColor(snap.systemCpuPercent()) + String.format(Locale.ROOT, "%.1f%%", snap.systemCpuPercent())
            : "§8n/a";
        lines.add(TAG + "§7CPU: §7Process " + procStr + " §8| §7System " + sysStr);

        if (!snap.groups().isEmpty()) {
            StringBuilder grp = new StringBuilder(TAG).append("§7Threads:");
            for (int i = 0; i < snap.groups().size(); i++) {
                GroupUsage g = snap.groups().get(i);
                String color = g.cpuPercent() < 0.5 ? "§8" : loadColor(g.cpuPercent() / Math.max(1, g.threadCount()));
                grp.append(i == 0 ? " " : " §8| ")
                    .append("§f").append(g.name()).append(' ')
                    .append(color).append(String.format(Locale.ROOT, "%.1f%%", g.cpuPercent()))
                    .append(" §7(").append(g.threadCount()).append(')');
            }
            lines.add(grp.toString());
        }

        if (!snap.topThreads().isEmpty()) {
            StringBuilder top = new StringBuilder(TAG).append("§7Top Threads:");
            for (int i = 0; i < snap.topThreads().size(); i++) {
                ThreadUsage t = snap.topThreads().get(i);
                top.append(i == 0 ? " " : "§8, ")
                    .append("§f").append(t.name()).append(' ')
                    .append(loadColor(t.cpuPercent()))
                    .append(String.format(Locale.ROOT, "%.1f%%", t.cpuPercent()));
            }
            lines.add(top.toString());
        }

        double[] cores = snap.perCorePercent();
        if (cores.length > 0) {
            if (cores.length <= FULL_CORES_INLINE_MAX) {
                appendCoreMatrix(lines, cores);
            } else {
                appendCoreSummary(lines, cores);
            }
        }
        return lines;
    }

    /** Renders the full per-core utilization table for explicit {@code /prts status cores} requests. */
    public static List<String> formatAllCores(Snapshot snap) {
        List<String> lines = new ArrayList<>();
        if (!snap.ready()) {
            lines.add(TAG + "§7CPU: §eCollecting initial sample §7(" + snap.availableCores()
                + " cores) - run again in 2s");
            return lines;
        }
        double[] cores = snap.perCorePercent();
        if (cores.length == 0) {
            lines.add(TAG + "§ePer-core metrics are unavailable on this platform §7(System "
                + (snap.systemCpuPercent() >= 0.0
                    ? String.format(Locale.ROOT, "%.1f%%", snap.systemCpuPercent()) : "n/a") + ")");
            return lines;
        }
        lines.add(TAG + "§b§l=== Per-Core CPU Utilization (" + cores.length + " cores) ===");
        appendCoreMatrix(lines, cores);
        return lines;
    }

    /** Renders per-worker CPU utilization for {@code /prts status workers}. */
    public static List<String> formatWorkers(Snapshot snap) {
        List<String> lines = new ArrayList<>();
        if (!snap.ready()) {
            lines.add(TAG + "§7Workers: §eCollecting initial sample §7- run again in 2s");
            return lines;
        }
        List<ThreadUsage> workers = snap.prtsWorkers();
        if (workers.isEmpty()) {
            lines.add(TAG + "§7PRTS Worker Threads: §enone active §7(parallel engine is in standby)");
            return lines;
        }
        double total = 0.0;
        double peak = -1.0;
        String peakName = workers.get(0).name();
        int active = 0;
        for (ThreadUsage w : workers) {
            total += w.cpuPercent();
            if (w.cpuPercent() > peak) {
                peak = w.cpuPercent();
                peakName = w.name();
            }
            if (w.cpuPercent() >= 5.0) {
                active++;
            }
        }
        double avg = total / workers.size();
        lines.add(TAG + "§b§l=== PRTS Worker Threads (" + workers.size() + ") ===");
        lines.add(String.format(Locale.ROOT,
            TAG + "§7Summary: §7total §f%.1f%% §8| §7avg %s%.1f%% §8| §7peak %s%.1f%% §7(%s) §8| §7active(>=5%%) §e%d§7/%d",
            total, loadColor(avg), avg, loadColor(Math.max(0.0, peak)), Math.max(0.0, peak),
            shortWorkerLabel(peakName), active, workers.size()));
        int width = workers.size() >= 100 ? 3 : 2;
        String fmt = TAG + "§7W %" + width + "d-%" + width + "d:";
        for (int base = 0; base < workers.size(); base += CORES_PER_LINE) {
            int end = Math.min(workers.size(), base + CORES_PER_LINE) - 1;
            StringBuilder row = new StringBuilder();
            row.append(String.format(Locale.ROOT, fmt, base, end));
            for (int i = base; i <= end; i++) {
                double pct = workers.get(i).cpuPercent();
                row.append(' ').append(cellColor(pct)).append(String.format(Locale.ROOT, "%3.0f%%", pct));
            }
            lines.add(row.toString());
        }
        return lines;
    }

    private static String shortWorkerLabel(String name) {
        int dash = name.lastIndexOf('-');
        if (dash >= 0 && dash + 1 < name.length()) {
            String suffix = name.substring(dash + 1);
            boolean digits = true;
            for (int i = 0; i < suffix.length(); i++) {
                if (!Character.isDigit(suffix.charAt(i))) {
                    digits = false;
                    break;
                }
            }
            if (digits) {
                return "W" + suffix;
            }
        }
        return name;
    }

    private static int workerSortKey(ThreadUsage u) {
        String name = u.name();
        int dash = name.lastIndexOf('-');
        if (dash >= 0 && dash + 1 < name.length()) {
            try {
                return Integer.parseInt(name.substring(dash + 1));
            } catch (NumberFormatException ignored) {
            }
        }
        return Integer.MAX_VALUE;
    }

    private static void appendCoreMatrix(List<String> lines, double[] cores) {
        int width = cores.length >= 100 ? 3 : 2;
        String fmt = TAG + "§7Cores %" + width + "d-%" + width + "d:";
        for (int base = 0; base < cores.length; base += CORES_PER_LINE) {
            int end = Math.min(cores.length, base + CORES_PER_LINE) - 1;
            StringBuilder row = new StringBuilder();
            row.append(String.format(Locale.ROOT, fmt, base, end));
            for (int i = base; i <= end; i++) {
                double pct = cores[i];
                row.append(' ').append(cellColor(pct)).append(String.format(Locale.ROOT, "%3.0f%%", pct));
            }
            lines.add(row.toString());
        }
    }

    private static void appendCoreSummary(List<String> lines, double[] cores) {
        double sum = 0.0;
        double peak = -1.0;
        int peakIdx = 0;
        int active = 0;
        int hot = 0;
        Integer[] order = new Integer[cores.length];
        for (int i = 0; i < cores.length; i++) {
            double v = cores[i];
            sum += v;
            if (v > peak) {
                peak = v;
                peakIdx = i;
            }
            if (v >= 10.0) {
                active++;
            }
            if (v >= 80.0) {
                hot++;
            }
            order[i] = i;
        }
        double avg = sum / cores.length;
        String hotColor = hot > 0 ? "§c" : "§a";
        lines.add(String.format(Locale.ROOT,
            TAG + "§7Cores (%d): avg %s%.0f%% §8| §7peak %s%.0f%% §7(C%d) §8| §7active(>=10%%) §e%d§7/%d §8| §7hot(>=80%%) %s%d",
            cores.length, loadColor(avg), avg, loadColor(Math.max(0.0, peak)), Math.max(0.0, peak),
            peakIdx, active, cores.length, hotColor, hot));

        java.util.Arrays.sort(order, (a, b) -> Double.compare(cores[b], cores[a]));
        StringBuilder top = new StringBuilder(TAG).append("§7Busiest Cores:");
        int shown = 0;
        for (int i = 0; i < order.length && shown < TOP_CORES_LIMIT; i++) {
            int idx = order[i];
            if (cores[idx] < 0.5 && shown > 0) {
                break;
            }
            top.append(shown == 0 ? " " : "§8, ")
                .append("§fC").append(idx).append(' ')
                .append(loadColor(cores[idx]))
                .append(String.format(Locale.ROOT, "%.0f%%", cores[idx]));
            shown++;
        }
        if (shown == 0 || peak < 0.5) {
            lines.add(TAG + "§7Busiest Cores: §8all idle (<1%) §8| §7use §b/prts status cores §7for all");
        } else {
            top.append(" §8(§7use §b/prts status cores §7for all§8)");
            lines.add(top.toString());
        }
    }

    private static String loadColor(double pct) {
        if (pct >= 80.0) {
            return "§c";
        }
        if (pct >= 50.0) {
            return "§e";
        }
        return "§a";
    }

    private static String cellColor(double pct) {
        if (pct < 0.5) {
            return "§8";
        }
        return loadColor(pct);
    }

    static void sample(long minIntervalNanos) {
        long now = System.nanoTime();
        long prev = lastSampleNanos;
        if (prev != 0L && now - prev < minIntervalNanos) {
            return;
        }
        synchronized (LOCK) {
            now = System.nanoTime();
            prev = lastSampleNanos;
            if (prev != 0L && now - prev < minIntervalNanos) {
                return;
            }
            Thread[] threads = listLiveThreads();
            Map<Long, Long> currThreadCpu = new HashMap<>(threads.length * 2);
            Map<Long, String> currThreadNames = new HashMap<>(threads.length * 2);
            if (CPU_TIME_SUPPORTED) {
                for (Thread t : threads) {
                    if (t == null) {
                        continue;
                    }
                    long id = t.threadId();
                    long cpu = THREAD_MX.getThreadCpuTime(id);
                    if (cpu >= 0L) {
                        currThreadCpu.put(id, cpu);
                        currThreadNames.put(id, t.getName());
                    }
                }
            }
            ProcStat currProc = readProcStat();
            int availableCores = Runtime.getRuntime().availableProcessors();

            if (prev != 0L && now > prev) {
                double elapsedNanos = (double) (now - prev);
                double processPct = -1.0;
                List<GroupUsage> groupUsages = List.of();
                List<ThreadUsage> topThreads = List.of();
                List<ThreadUsage> prtsWorkers = List.of();
                if (CPU_TIME_SUPPORTED && !prevThreadCpu.isEmpty()) {
                    double totalDelta = 0.0;
                    double[] bucketDelta = new double[5];
                    int[] bucketCount = new int[5];
                    List<ThreadUsage> all = new ArrayList<>();
                    List<ThreadUsage> workers = new ArrayList<>();
                    for (Map.Entry<Long, Long> entry : currThreadCpu.entrySet()) {
                        long id = entry.getKey();
                        long curr = entry.getValue();
                        Long before = prevThreadCpu.get(id);
                        long delta = before == null ? 0L : Math.max(0L, curr - before);
                        double pct = (delta / elapsedNanos) * 100.0;
                        String name = currThreadNames.getOrDefault(id, "thread-" + id);
                        int bucket = classifyThread(name);
                        bucketDelta[bucket] += pct;
                        bucketCount[bucket]++;
                        totalDelta += pct;
                        if (bucket == 1) {
                            workers.add(new ThreadUsage(name, pct));
                        }
                        if (pct >= 0.2) {
                            all.add(new ThreadUsage(name, pct));
                        }
                    }
                    processPct = totalDelta;
                    String[] labels = {"Main", "PRTS Workers", "Chunk/IO", "Netty", "Other"};
                    List<GroupUsage> groups = new ArrayList<>(5);
                    for (int i = 0; i < labels.length; i++) {
                        if (bucketCount[i] > 0) {
                            groups.add(new GroupUsage(labels[i], bucketDelta[i], bucketCount[i]));
                        }
                    }
                    groupUsages = List.copyOf(groups);
                    all.sort(Comparator.comparingDouble(ThreadUsage::cpuPercent).reversed());
                    topThreads = List.copyOf(all.subList(0, Math.min(TOP_THREADS_LIMIT, all.size())));
                    workers.sort(Comparator.comparingInt(RuntimeResourceMonitor::workerSortKey)
                        .thenComparing(ThreadUsage::name));
                    prtsWorkers = List.copyOf(workers);
                }

                double sysPct = -1.0;
                double[] perCore = new double[0];
                if (currProc != null && prevTotalCpu != null) {
                    sysPct = cpuUsagePercent(prevTotalCpu, currProc.total);
                    int coreCount = currProc.cores.size();
                    perCore = new double[coreCount];
                    for (int i = 0; i < coreCount; i++) {
                        long[] p = prevCoreCpu.get(i);
                        long[] c = currProc.cores.get(i);
                        perCore[i] = (p != null && c != null) ? cpuUsagePercent(p, c) : 0.0;
                    }
                } else {
                    sysPct = fallbackSystemCpuPercent();
                }

                latest = new Snapshot(true, availableCores, processPct, sysPct, perCore,
                    groupUsages, topThreads, prtsWorkers, threads.length);
            }

            lastSampleNanos = now;
            prevThreadCpu = currThreadCpu;
            if (currProc != null) {
                prevTotalCpu = currProc.total;
                prevCoreCpu = currProc.cores;
            }
        }
    }

    private static int classifyThread(String name) {
        if (name == null) {
            return 4;
        }
        if ("Server thread".equals(name)) {
            return 0;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.startsWith("prts-") || lower.contains("prts-worker")) {
            return 1;
        }
        if (lower.startsWith("worker-main") || lower.startsWith("io-worker")
            || lower.contains("chunk") || lower.contains("light") || lower.contains("region")) {
            return 2;
        }
        if (lower.contains("netty")) {
            return 3;
        }
        return 4;
    }

    private static Thread[] listLiveThreads() {
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root != null && root.getParent() != null) {
            root = root.getParent();
        }
        if (root == null) {
            return new Thread[0];
        }
        int estimate = Math.max(32, root.activeCount() + 16);
        Thread[] buf = new Thread[estimate];
        int count = root.enumerate(buf, true);
        while (count >= buf.length) {
            buf = new Thread[buf.length * 2];
            count = root.enumerate(buf, true);
        }
        if (count == buf.length) {
            return buf;
        }
        Thread[] trimmed = new Thread[count];
        System.arraycopy(buf, 0, trimmed, 0, count);
        return trimmed;
    }

    private record ProcStat(long[] total, Map<Integer, long[]> cores) {
    }

    private static ProcStat readProcStat() {
        if (!Files.isReadable(PROC_STAT)) {
            return null;
        }
        try {
            long[] total = null;
            Map<Integer, long[]> cores = new HashMap<>();
            for (String line : Files.readAllLines(PROC_STAT, StandardCharsets.US_ASCII)) {
                if (!line.startsWith("cpu")) {
                    break;
                }
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 5) {
                    continue;
                }
                long idle = parseLong(parts[4]) + (parts.length > 5 ? parseLong(parts[5]) : 0L);
                long sum = 0L;
                for (int i = 1; i < parts.length; i++) {
                    sum += parseLong(parts[i]);
                }
                long[] pair = new long[] {sum - idle, sum};
                if ("cpu".equals(parts[0])) {
                    total = pair;
                } else {
                    try {
                        int coreIdx = Integer.parseInt(parts[0].substring(3));
                        cores.put(coreIdx, pair);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return total == null ? null : new ProcStat(total, cores);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static double cpuUsagePercent(long[] prev, long[] curr) {
        long dTotal = curr[1] - prev[1];
        if (dTotal <= 0L) {
            return 0.0;
        }
        long dBusy = Math.max(0L, curr[0] - prev[0]);
        return Math.min(100.0, (dBusy * 100.0) / dTotal);
    }

    private static double fallbackSystemCpuPercent() {
        try {
            var os = ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sunOs) {
                double load = sunOs.getCpuLoad();
                return load >= 0.0 ? load * 100.0 : -1.0;
            }
        } catch (Throwable ignored) {
        }
        return -1.0;
    }
}
