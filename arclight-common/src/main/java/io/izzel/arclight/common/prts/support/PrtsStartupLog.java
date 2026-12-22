/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Structured five-stage startup logger for PRTS. Uses restrained Minecraft color codes (avoiding
 * {@code §l} bold which TerminalConsoleAppender maps to SGR 21 double-underline) so consoles show
 * clean color hierarchy and log files strip formatting automatically.
 */
public final class PrtsStartupLog {

    private static final Logger LOGGER = LogManager.getLogger("PRTS");
    private static final String TAG = "§b[PRTS]§r ";
    private static final String RULE = TAG + "§3================================================================";

    private static final AtomicBoolean BOOTSTRAP_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean KERNEL_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean MODCOMPAT_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean BRIDGE_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean READY_LOGGED = new AtomicBoolean();
    private static volatile long bootStartNanos = System.nanoTime();

    /** Snapshot passed from the kernel wiring phase without pulling kernel types into support. */
    public record KernelStage(boolean kernelEnabled, boolean entityParallel, boolean chunkParallel,
                              boolean modParallel, int declaredWorkers, int effectiveWorkers,
                              int maxWorkers, int availableCores, int reachableSeams,
                              int totalSeams, List<String> unreachableSeams) {
    }

    /** Snapshot passed from the mod-compatibility and topology initialization phase. */
    public record ModCompatStage(int builtInRules, int customRules, boolean customYamlLoaded,
                                 int pinnedL0Mods, List<String> kernelGuards,
                                 List<String> modPatches) {
    }

    /** Snapshot passed once worlds and plugins have finished loading. */
    public record ReadyStage(boolean kernelEnabled, boolean anyParallel, int activeWorkers,
                             int configuredWorkers, List<String> worlds) {
    }

    private PrtsStartupLog() {
    }

    /** Logs the PRTS header, runtime environment, and Stage 1 configuration/mixin summary. */
    public static void logBootstrap(String platformName, List<String> mixinGroups, long elapsedMs) {
        if (!BOOTSTRAP_LOGGED.compareAndSet(false, true)) {
            return;
        }
        bootStartNanos = System.nanoTime();
        String version = displayVersion();
        String platform = platformDisplay(platformName);
        int cores = Runtime.getRuntime().availableProcessors();
        double maxGb = Runtime.getRuntime().maxMemory() / (1024.0 * 1024.0 * 1024.0);
        String javaVer = System.getProperty("java.version", "unknown");
        String vmVendor = shortVendor(System.getProperty("java.vm.vendor", ""));
        String gcName = detectGcName();

        LOGGER.info(RULE);
        LOGGER.info(TAG + "  §bPRTS Multithreading §f{}", version);
        LOGGER.info(TAG + "  §7Platform : §fMinecraft 1.21.1 §7| §f{} §7| §fPaper API 1.21.1", platform);
        LOGGER.info(String.format(Locale.ROOT,
            TAG + "  §7Runtime  : §fJava %s%s §7| §f%d CPU cores §7| §fHeap %.1f GB §7(%s)",
            javaVer, vmVendor.isEmpty() ? "" : " (" + vmVendor + ")", cores, maxGb, gcName));
        LOGGER.info(RULE);

        boolean fixesOn = PrtsConfigManager.isEnabled(PrtsConfigManager.FIXES);
        boolean modSupportOn = PrtsConfigManager.isEnabled(PrtsConfigManager.MODSUPPORT);
        boolean kernelOn = PrtsConfigManager.isEnabled(PrtsConfigManager.KERNEL);
        Map<String, Boolean> modFeatures = PrtsConfigManager.features(PrtsConfigManager.MODSUPPORT);
        String modStatus = modSupportOn
            ? "§aON §7(" + countEnabled(modFeatures) + "/" + modFeatures.size() + " optional guards enabled)"
            : "§eOFF";

        LOGGER.info(TAG + "§b[1/5] §fLoading configuration §7(prts-config/) ...");
        LOGGER.info(TAG + "      §7fixes.yml      : {}", onOffBadge(fixesOn));
        LOGGER.info(TAG + "      §7modsupport.yml : {}", modStatus);
        LOGGER.info(TAG + "      §7kernel.yml     : {}", onOffBadge(kernelOn));
        LOGGER.info(TAG + "      §7Mixins queued  : §f{} §7({} ms)",
            String.join(", ", mixinGroups), Math.max(0L, elapsedMs));
    }

    /** Logs Stage 2 kernel domain wiring, worker sizing, and seam reachability. */
    public static void logKernelWired(KernelStage stage) {
        if (!KERNEL_LOGGED.compareAndSet(false, true) || stage == null) {
            return;
        }
        boolean parallelActive = stage.kernelEnabled()
            && (stage.entityParallel() || stage.chunkParallel() || stage.modParallel());
        String mode = parallelActive ? "§aParallel Active"
            : (stage.kernelEnabled() ? "§eKernel Enabled §7(no parallel domains)" : "§eStandby");
        String poolLine;
        if (!parallelActive) {
            poolLine = "§7inactive (standby)";
        } else if (stage.declaredWorkers() <= 0) {
            poolLine = String.format(Locale.ROOT, "§f%d workers §7(auto from %d cores)",
                stage.effectiveWorkers(), stage.availableCores());
        } else {
            poolLine = String.format(Locale.ROOT, "§f%d workers §7(configured)", stage.effectiveWorkers());
        }
        String seamColor = stage.unreachableSeams().isEmpty() ? "§a" : "§c";

        LOGGER.info(TAG + "§b[2/5] §fWiring parallel kernel domains ...");
        LOGGER.info(TAG + "      §7Mode           : {}", mode);
        LOGGER.info(TAG + "      §7Worker pool    : {}", poolLine);
        LOGGER.info(TAG + "      §7Entity & AI    : {}", onOffBadge(stage.kernelEnabled() && stage.entityParallel()));
        LOGGER.info(TAG + "      §7Chunk & Light  : {}", onOffBadge(stage.kernelEnabled() && stage.chunkParallel()));
        LOGGER.info(TAG + "      §7Mod Compat     : {}", onOffBadge(stage.kernelEnabled() && stage.modParallel()));
        LOGGER.info(TAG + "      §7Kernel seams   : {}{}/{} reachable §7| Event fast-probes: §ainstalled",
            seamColor, stage.reachableSeams(), stage.totalSeams());
        if (!stage.unreachableSeams().isEmpty()) {
            LOGGER.warn(TAG + "      §cSeam warnings  : §c{} unreachable §7({})",
                stage.unreachableSeams().size(), String.join(", ", stage.unreachableSeams()));
        }
    }

    /** Logs Stage 3 topology rule loading and matched mod concurrency/compatibility guard counts. */
    public static void logModCompat(ModCompatStage stage) {
        if (!MODCOMPAT_LOGGED.compareAndSet(false, true) || stage == null) {
            return;
        }
        String rulesLine = stage.customYamlLoaded() && stage.customRules() > 0
            ? String.format(Locale.ROOT, "§f%d built-in §7(+%d custom)", stage.builtInRules(), stage.customRules())
            : "§f" + stage.builtInRules() + " built-in";
        LOGGER.info(TAG + "§b[3/5] §fInitializing mod compatibility & topology ...");
        LOGGER.info(TAG + "      §7Topology rules : {}", rulesLine);
        LOGGER.info(TAG + "      §7Kernel guards  : {}", formatModCount(stage.kernelGuards().size()));
        LOGGER.info(TAG + "      §7Mod patches    : {}", formatModCount(stage.modPatches().size()));
    }

    /** Logs Stage 4 Paper/Bukkit plugin bridge state right after post-world plugins finish enabling. */
    public static void logPluginBridge(int totalPlugins, int paperPlugins, int bukkitPlugins) {
        if (!BRIDGE_LOGGED.compareAndSet(false, true)) {
            return;
        }
        LOGGER.info(TAG + "§b[4/5] §fInitializing Paper / Bukkit plugin bridge ...");
        LOGGER.info(TAG + "      §7Plugin loader  : §fPaper 1.21.1 + Spigot/Bukkit bridge §aready");
        LOGGER.info(TAG + "      §7Plugins loaded : §f{} total §7({} Paper, {} Bukkit/Spigot)",
            totalPlugins, paperPlugins, bukkitPlugins);
    }

    /** Logs Stage 5 startup completion once worlds and server initialization have finished. */
    public static void logReady(ReadyStage stage) {
        if (!READY_LOGGED.compareAndSet(false, true) || stage == null) {
            return;
        }
        double elapsedSec = Math.max(0L, System.nanoTime() - bootStartNanos) / 1_000_000_000.0;
        LOGGER.info(TAG + "§b[5/5] §aPRTS startup complete");
        LOGGER.info(TAG + "      §7Worlds loaded  : §f{}", stage.worlds().size());
        LOGGER.info(TAG + "      §7Commands       : §b/prts status §7| §b/prts kernel §7| §b/prts kernel modcompat §7| §b/prts reload");
        LOGGER.info(String.format(Locale.ROOT,
            TAG + "§dPRTS loaded successfully (%.1fs)", elapsedSec));
    }

    /** Formats matched kernel-level mod concurrency guards from real mixin admission decisions. */
    public static List<String> matchedKernelGuards() {
        List<String> out = new ArrayList<>();
        if (PrtsSeams.decidedToApply("io.izzel.arclight.common.prts.modsupport.create.PrtsCreateTorquePropagatorMixin")) {
            out.add("Create");
        }
        if (PrtsSeams.decidedToApply("io.izzel.arclight.common.prts.modsupport.create.PrtsCreateRnsClaimerHolderMixin")) {
            out.add("CreateRNS");
        }
        if (PrtsSeams.decidedToApply("io.izzel.arclight.common.prts.modsupport.create.PrtsCreateRnsPlusMixedClaimsMixin")
                || PrtsSeams.decidedToApply("io.izzel.arclight.common.prts.modsupport.create.PrtsCreateRnsPlusSpawnerMiningMixin")) {
            out.add("CreateRNSPlus");
        }
        if (PrtsSeams.decidedToApply("io.izzel.arclight.common.prts.modsupport.minecolonies.PrtsMineColoniesColonyTickMixin")) {
            out.add("MineColonies");
        }
        return out;
    }

    /** Formats matched optional mod compatibility patches from real mixin admission decisions. */
    public static List<String> matchedModPatches() {
        List<String> out = new ArrayList<>();
        if (anyDecided(
                "io.izzel.arclight.common.prts.modsupport.create.PrtsCreateTreeCutterMixin",
                "io.izzel.arclight.common.prts.modsupport.create.PrtsCreateFunnelPickupGuardMixin")) {
            out.add("Create");
        }
        if (anyDecided("io.izzel.arclight.common.prts.modsupport.minecolonies.PrtsMineColoniesDiscoverMixin")) {
            out.add("MineColonies");
        }
        if (anyDecided("io.izzel.arclight.common.prts.modsupport.functionalstorage.PrtsFunctionalStorageConnectedDrawersMixin")) {
            out.add("FunctionalStorage");
        }
        if (anyDecided(
                "io.izzel.arclight.common.prts.modsupport.sable.PrtsSableVoxelCacheMixin",
                "io.izzel.arclight.common.prts.modsupport.sable.PrtsSablePhysicsPipelineMixin",
                "io.izzel.arclight.common.prts.modsupport.sable.PrtsSableRopeMixin")) {
            out.add("Sable");
        }
        if (anyDecided(
                "io.izzel.arclight.common.prts.modsupport.sbw.PrtsSbwMotionSyncMixin",
                "io.izzel.arclight.common.prts.modsupport.sbw.PrtsSbwParticleToolMixin",
                "io.izzel.arclight.common.prts.modsupport.sbw.PrtsSbwMinecraftUtilMixin",
                "io.izzel.arclight.common.prts.modsupport.sbw.PrtsSbwProjectileLifeMixin")) {
            out.add("SBW");
        }
        if (anyDecided("io.izzel.arclight.common.prts.modsupport.tacz.PrtsTaczRespawnPacketMixin")) {
            out.add("TaCZ");
        }
        return out;
    }

    /** Resets one-shot guards; intended for unit tests only. */
    public static void resetForTests() {
        BOOTSTRAP_LOGGED.set(false);
        KERNEL_LOGGED.set(false);
        MODCOMPAT_LOGGED.set(false);
        BRIDGE_LOGGED.set(false);
        READY_LOGGED.set(false);
    }

    private static String onOffBadge(boolean enabled) {
        return enabled ? "§aON" : "§eOFF";
    }

    private static String displayVersion() {
        String raw = PrtsVersion.version();
        return raw.startsWith("PRTS-") ? raw.substring("PRTS-".length()) : raw;
    }

    private static String platformDisplay(String platformName) {
        if (!"NeoForge".equals(platformName)) {
            return platformName;
        }
        try {
            Class<?> fmlLoader = Class.forName("net.neoforged.fml.loading.FMLLoader");
            Object versionInfo = fmlLoader.getMethod("versionInfo").invoke(null);
            if (versionInfo != null) {
                Object nfVer = versionInfo.getClass().getMethod("neoForgeVersion").invoke(versionInfo);
                if (nfVer != null && !nfVer.toString().isBlank()) {
                    return "NeoForge " + nfVer;
                }
            }
        } catch (Throwable ignored) {
        }
        return platformName;
    }

    private static String formatModCount(int count) {
        if (count <= 0) {
            return "§70 mods active";
        }
        return count == 1 ? "§a1 mod active" : "§a" + count + " mods active";
    }

    private static boolean anyDecided(String... mixins) {
        for (String mixin : mixins) {
            if (PrtsSeams.decidedToApply(mixin)) {
                return true;
            }
        }
        return false;
    }

    private static int countEnabled(Map<String, Boolean> features) {
        int count = 0;
        for (Boolean value : features.values()) {
            if (Boolean.TRUE.equals(value)) {
                count++;
            }
        }
        return count;
    }

    private static String shortVendor(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("azul") || lower.contains("zulu")) {
            return "Zulu";
        }
        if (lower.contains("eclipse") || lower.contains("adoptium") || lower.contains("temurin")) {
            return "Temurin";
        }
        if (lower.contains("oracle")) {
            return "Oracle";
        }
        if (lower.contains("amazon") || lower.contains("corretto")) {
            return "Corretto";
        }
        if (lower.contains("graal")) {
            return "GraalVM";
        }
        return raw.length() <= 18 ? raw : raw.substring(0, 18);
    }

    private static String detectGcName() {
        try {
            Set<String> names = new LinkedHashSet<>();
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                String n = gc.getName();
                if (n != null && !n.isBlank()) {
                    names.add(n);
                }
            }
            for (String n : names) {
                if (n.contains("ZGC")) {
                    return "ZGC";
                }
                if (n.contains("Shenandoah")) {
                    return "Shenandoah";
                }
                if (n.contains("G1")) {
                    return "G1GC";
                }
                if (n.contains("PS ") || n.contains("Parallel")) {
                    return "ParallelGC";
                }
            }
            return names.isEmpty() ? "default GC" : names.iterator().next();
        } catch (Throwable ignored) {
            return "default GC";
        }
    }
}
