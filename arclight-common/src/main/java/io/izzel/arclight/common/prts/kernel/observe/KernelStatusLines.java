/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.observe;

import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsSeams;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** High-level operator summary lines for {@code /prts status}, {@code /prts reload}, and {@code /prts kernel}. */
public final class KernelStatusLines {

    private static final String TAG = "§b[PRTS]§r ";

    private KernelStatusLines() {
    }

    /** Renders the full executive status summary including engine state, TPS/memory, and CPU/thread usage. */
    public static List<String> status(KernelModule module) {
        List<String> lines = new ArrayList<>(12);
        lines.add(engineLine(module));
        lines.add(healthLine());
        lines.addAll(RuntimeResourceMonitor.formatLines(RuntimeResourceMonitor.snapshot()));
        lines.add(diagnosticsLine(module));
        appendSeamWarning(lines);
        return lines;
    }

    /** Renders a compact engine-state summary without CPU/core tables (used by {@code /prts reload}). */
    public static List<String> compact(KernelModule module) {
        List<String> lines = new ArrayList<>(3);
        lines.add(engineLine(module));
        lines.add(diagnosticsLine(module));
        appendSeamWarning(lines);
        return lines;
    }

    private static String engineLine(KernelModule module) {
        if (!KernelSettings.enabled()) {
            return TAG + "§7Engine: §eStandby §7(standard single-threaded mode)";
        }
        List<String> active = new ArrayList<>(3);
        if (KernelSettings.entityParallel()) {
            active.add("Entity & AI");
        }
        if (KernelSettings.chunkParallel()) {
            active.add("Chunk & Light");
        }
        if (KernelSettings.modParallel()) {
            active.add("Mod Compat");
        }
        int configured = KernelSettings.workerCountDeclared();
        int live = module.activeWorkers();
        String workers = live > 0
            ? "§e" + live + (configured <= 0 ? " §7workers (auto)" : "§7/" + configured + " workers")
            : (configured <= 0 ? "§eauto §7workers" : "§e" + configured + " §7workers");
        if (active.isEmpty()) {
            return TAG + "§7Engine: §eKernel enabled §7(no parallel domains active)";
        }
        return TAG + "§7Engine: §aParallel active §7(§f" + String.join("§7, §f", active)
            + "§7) §8| " + workers;
    }

    private static String healthLine() {
        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long maxMb = rt.maxMemory() / (1024L * 1024L);
        int heapPct = maxMb > 0L ? (int) Math.min(100L, (usedMb * 100L) / maxMb) : 0;
        String heapColor = heapPct >= 90 ? "§c" : (heapPct >= 75 ? "§e" : "§a");
        String heap = String.format(Locale.ROOT, "§7Heap %s%.2f §7/ %.2f GB (%s%d%%§7)",
            heapColor, usedMb / 1024.0, maxMb / 1024.0, heapColor, heapPct);
        MinecraftServer server = safeServer();
        if (server == null) {
            return TAG + "§7Health: " + heap;
        }
        double mspt = server.getAverageTickTimeNanos() / 1_000_000.0;
        double tps = mspt <= 0.0 ? 20.0 : Math.min(20.0, 1000.0 / Math.max(mspt, 50.0));
        String tpsColor = tps >= 19.5 ? "§a" : (tps >= 17.0 ? "§e" : "§c");
        String msptColor = mspt <= 35.0 ? "§a" : (mspt <= 50.0 ? "§e" : "§c");
        return String.format(Locale.ROOT, TAG + "§7Health: %s%.1f TPS §8| %s%.1f ms/t §8| %s",
            tpsColor, tps, msptColor, mspt, heap);
    }

    private static String diagnosticsLine(KernelModule module) {
        if (KernelSettings.diagnosticsLogging() || module.diagnosticProfilingActive()) {
            return TAG + "§7Diagnostics: §eProfiling active §7(ticks=" + module.tickIndex() + ")";
        }
        return TAG + "§7Diagnostics: §aSilent §7(low-overhead production mode)";
    }

    private static void appendSeamWarning(List<String> lines) {
        List<String> gaps = new ArrayList<>();
        for (PrtsSeams.SeamState seam : PrtsSeams.states(KernelSettings::categoryEnabled)) {
            if (!seam.reachable()) {
                gaps.add(seam.seam().seamId());
            }
        }
        if (!gaps.isEmpty()) {
            lines.add(TAG + "§cWarning: " + gaps.size()
                + " kernel hook(s) unreachable; ensure core fixes are active");
        }
    }

    private static MinecraftServer safeServer() {
        try {
            return ArclightServer.getMinecraftServer();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
