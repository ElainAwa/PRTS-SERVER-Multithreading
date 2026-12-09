/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The PRTS configuration layout: one file per category under {@code prts-config/}, generated on
 * first start and brought up to this build's layout without touching an operator value. Never
 * fails the start - a broken file keeps the built-in default and is reported through {@link #problems()}.
 */
public final class PrtsConfigManager {

    public static final String FIXES = "fixes";
    public static final String MODSUPPORT = "modsupport";
    public static final String PERFORMANCE = "performance";
    public static final String OPTIONAL_SERVERCORE = "optional-servercore";
    public static final String KERNEL = "kernel";

    private static final String VERSION = "3";

    private static final String AUTO = "auto";

    private static final String HEADER =
        "# PRTS configuration. Generated on first start; operator values are preserved on upgrade.\n"
            + "# Reload with /prts reload (no restart).\n";

    private record KeyDoc(String key, String comment) {
    }

    private record Section(String title, List<KeyDoc> items) {
    }

    private static final Map<String, List<Section>> LAYOUTS = new LinkedHashMap<>();

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    private static final Map<String, Boolean> ENABLED = new ConcurrentHashMap<>();

    private static final Map<String, Map<String, Boolean>> FEATURES = new ConcurrentHashMap<>();

    private static final Map<String, Map<String, Integer>> NUMBERS = new ConcurrentHashMap<>();

    private static final Map<String, String> PROBLEMS = new ConcurrentHashMap<>();

    private static final Map<String, String> UPGRADES = new ConcurrentHashMap<>();

    private static final CopyOnWriteArrayList<Runnable> RELOAD_LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile boolean loaded;

    /** One declared category file: its path, default switch, switches and numbers, and its purpose text. */
    public record Entry(String file, boolean defaultEnabled, Map<String, Boolean> features,
                        Map<String, IntSetting> numbers, String comment) {

        public Entry(String file, boolean defaultEnabled, Map<String, Boolean> features, String comment) {
            this(file, defaultEnabled, features, Map.of(), comment);
        }
    }

    /**
     * One whole-number setting: the default written into a generated file, and the range an operator
     * edit is clamped to (an out-of-range value is clamped and reported, never applied as written).
     */
    public record IntSetting(int defaultValue, int min, int max) {

        public IntSetting {
            if (min > max) {
                throw new IllegalArgumentException("empty range [" + min + ", " + max + "]");
            }
            if (defaultValue < min || defaultValue > max) {
                throw new IllegalArgumentException("default " + defaultValue + " outside [" + min + ", " + max + "]");
            }
        }
    }

    static {
        ENTRIES.put(FIXES, new Entry("fixes.yml", true, Map.of(),
            "# Correctness fixes (crashes, injection anchors, serialization fallbacks)."));
        ENTRIES.put(MODSUPPORT, new Entry("modsupport.yml", true, modSupportFeatures(),
            modSupportNumbers(),
            "# Mod interoperability ('auto' applies only when the matching mod is present)."));
        ENTRIES.put(PERFORMANCE, new Entry("performance.yml", true, Map.of(),
            "# Performance work outside parallel kernel seams."));
        ENTRIES.put(OPTIONAL_SERVERCORE, new Entry("optional/servercore.yml", false, journalFeatures(),
            journalNumbers(),
            "# Optional reliable chunk-save journal (opt-in; mutually exclusive with external ServerCore)."));
        ENTRIES.put(KERNEL, new Entry("kernel.yml", false, kernelFeatures(), kernelNumbers(),
            "# Parallel kernel configuration (scheduling, tick loop, chunk pipeline, entities, lighting, network, storage)."));

        LAYOUTS.put("modsupport.yml", modSupportLayout());
        LAYOUTS.put("optional/servercore.yml", journalLayout());
        LAYOUTS.put("kernel.yml", kernelLayout());
    }

    private static KeyDoc doc(String key, String comment) {
        return new KeyDoc(key, comment);
    }

    private static Section section(String title, KeyDoc... items) {
        return new Section(title, List.of(items));
    }

    private static List<Section> modSupportLayout() {
        return List.of(
            section("General",
                doc("preload-bungee-chat-classes", "Preload Bungee chat classes at startup for plugin compatibility."),
                doc("disable-bukkit-reload-command", "Disable /reload and /bukkit:reload to avoid hybrid mod/plugin reload corruption.")),
            section("Create",
                doc("guard-create-funnel-pickup", "Skip Create funnel pickups whose filter state cannot be read instead of throwing."),
                doc("guard-create-tree-cutter-bounds", "Treat unloaded chunks as air during Create saw tree scans so saws never force-load chunk rings."),
                doc("tree-cutter-node-budget", "Max block lookups per Create tree scan (0 = unbounded, range 0..65536)."),
                doc("tree-cutter-time-budget-ms", "Max wall time per Create tree scan in ms (0 = unbounded, range 0..60000).")),
            section("Sable / Physics",
                doc("guard-sable-voxel-cache", "Guard memoized voxel lookups under a lock to prevent concurrent cache corruption."),
                doc("serialize-sable-native-calls", "Serialize physics step and rope native calls so the native library is never re-entered concurrently.")),
            section("MineColonies & Recipes",
                doc("guard-minecolonies-compat-discovery", "Isolate failing MineColonies compatibility scans so remaining steps still complete."),
                doc("narrow-unlockable-recipes-login-sync", "Send recipe refresh packets only to the logging-in player instead of all online players.")),
            section("Superb Warfare (SBW)",
                doc("shorten-sbw-projectile-life", "Use a shorter default lifetime for SBW projectiles."),
                doc("spread-sbw-motion-sync", "Use a wider motion-sync interval for fast SBW projectiles."),
                doc("narrow-sbw-particle-viewers", "Send SBW particles only to players within 96 blocks."),
                doc("throttle-sbw-iff-payloads", "Send SBW friend-or-foe updates every third tick when using mod defaults."),
                doc("narrow-sbw-vehicle-shoot", "Send SBW shoot broadcasts only to players tracking the vehicle.")),
            section("TaCZ",
                doc("resync-tacz-gun-state-on-respawn", "Re-send TaCZ gun state after respawn when skin refresh packets push out the initial state.")));
    }

    private static List<Section> journalLayout() {
        return List.of(
            section("Reliable Chunk Save Journal",
                doc("reliable-chunk-save", "Write each flush cycle to a journal before touching region files and replay after unclean exits."),
                doc("journal-interval-seconds", "Interval between journal flush cycles in seconds (range 5..3600)."),
                doc("journal-chunks-per-tick", "Max chunks serialized per tick during a journal cycle (range 1..4096).")));
    }

    private static List<Section> kernelLayout() {
        return List.of(
            section("Core Parallel Switches",
                doc("entity-parallel", "Parallel entity, AI, block-entity, scheduled/random tick, and multi-world execution."),
                doc("chunk-parallel", "Parallel chunk generation, light solving, and concurrent region I/O / saving."),
                doc("worker-count", "Worker pool size (0 = auto from CPU count, range 0..32).")),
            section("Worker Pool & Batching",
                doc("worker-queue-cap", "Max in-flight worker batches before backpressure (range 1..4096)."),
                doc("worker-batch-chunks", "Chunk span grouped into one worker batch (range 1..64)."),
                doc("worker-deadline-grace-ms", "Extra merge-wait grace past tick boundary in ms (range 0..1000)."),
                doc("worker-retry-budget", "Retry budget for retryable worker faults (range 0..2)."),
                doc("commit-lanes", "Parallel commit lanes (0 = server thread only, range 0..16)."),
                doc("scale-entity-budget", "Entity scale budget per tick window (range 1..1000000).")),
            section("Write Guard & Intent Routing",
                doc("write-path-guard", "Observe world write paths by thread and holder."),
                doc("enforce-unregistered-writes", "Refuse unregistered off-thread writes instead of only recording them."),
                doc("route-unregistered-writes", "Defer unregistered writes into the intent queue instead of running inline."),
                doc("commit-intents", "Apply queued intents on the server thread during the commit phase."),
                doc("intent-queue-cap", "Per-world intent queue capacity (range 1..65536)."),
                doc("commit-budget", "Max intents drained per tick commit walk (range 1..4096)."),
                doc("retry-budget", "Retry budget for retryable deferred intents (range 0..16).")),
            section("Metering & Tick Budgets",
                doc("self-timers", "Enable per-class wall-time self timers."),
                doc("share-table", "Enable time-budget share table across domains and worlds."),
                doc("wait-registry", "Enable wait-point registry and bounded wait accounting."),
                doc("self-window-seconds", "Self-timer aggregation window in seconds (range 600..86400)."),
                doc("self-warmup-seconds", "Leading warm-up window in seconds (range 0..3600)."),
                doc("e-budget-ms", "Target tick time budget in ms (range 1..1000)."),
                doc("world-share-ms", "Fair per-world share inside the tick budget in ms (range 1..1000)."),
                doc("reserve-ms", "Reserve budget for forced materialization or migration waits in ms (range 0..500)."),
                doc("host-overhead-ms", "Host overhead reserved outside domain budgets in ms (range 0..500)."),
                doc("quota-entity-ms", "Entity family wall-time quota per segment second in ms (range 0..1000)."),
                doc("quota-machine-ms", "Machine family wall-time quota per segment second in ms (range 0..1000)."),
                doc("wait-bound-ms", "Upper bound for one registered wait in ms (range 1..60000).")),
            section("Wait Ladder & Safety Controls",
                doc("refuse-unregistered-waits", "Report a refusal code for waits not covered by a registered wait point."),
                doc("wait-actions", "Run wait-ladder actions when a wait rung is reached."),
                doc("wait-rollback-ticks", "Clean ticks required before stepping down wait-ladder state (range 1..600)."),
                doc("degrade-actions", "Run degrade-ladder actions under sustained budget overrun."),
                doc("degrade-rollback-ticks", "Clean ticks required before stepping down degrade state (range 1..600)."),
                doc("safety-net", "Enable safety-net zero-effect and cascade monitoring."),
                doc("safety-degrade", "Allow safety-net to trigger automatic degradation."),
                doc("safety-zero-effect-ticks", "Consecutive zero-effect ticks before safety-net trips (range 1..6000)."),
                doc("safety-cascade-cap", "Max safety cascades before latching (range 1..64)."),
                doc("dual-exits", "Enable dual-exit window tracking."),
                doc("exit-window-ticks", "Window length in ticks for dual-exit checks (range 1..6000).")),
            section("Advanced / Internal Contracts (auto-managed when entity-parallel is true)",
                doc("tick-plan", "Freeze per-tick job graph, commit order, and share plan."),
                doc("write-version-slots", "Track write-domain version slots across ticks."),
                doc("write-owner-grants", "Issue exclusive owner grants for planned jobs."),
                doc("write-controlled-slot", "Claim declared domain write sets through controlled slots."),
                doc("job-graph", "Schedule declared jobs through the dependency job graph."),
                doc("pipeline-jobs", "Declare chunk-pipeline mailbox drain rounds as planned batch jobs (requires tick-plan)."),
                doc("commit-log", "Record ordered commits in per-(world, domain) replayable ring logs."),
                doc("product-commit", "Attach schema version, instance identity, and effect records to commit-log rows."),
                doc("plan-feedback", "Feed runtime observations back into the next tick plan."),
                doc("r02-identity-digest", "Publish entity identity digests for diagnostic readouts."),
                doc("world-set-readouts", "Publish world-set plan/commit alignment readouts."),
                doc("job-queue-cap", "Max job declarations accepted per tick (range 1..16384)."),
                doc("commit-ring-cap", "Per-(world, domain) commit-log ring capacity (range 1..65536)."),
                doc("plan-history-cap", "Recent tick plans retained for order lookup (range 1..64)."),
                doc("product-schema-version", "Product-commit schema version (-1 = unset, range -1..255)."),
                doc("effect-capacity-bytes", "In-memory effect store byte capacity (range 0..1073741824)."),
                doc("effect-capacity-records", "In-memory effect store record capacity (range 0..1048576).")));
    }

    private static Map<String, Boolean> modSupportFeatures() {
        Map<String, Boolean> features = new LinkedHashMap<>();
        features.put("preload-bungee-chat-classes", true);
        features.put("disable-bukkit-reload-command", false);
        features.put("guard-create-funnel-pickup", false);
        features.put("guard-create-tree-cutter-bounds", true);
        features.put("guard-sable-voxel-cache", true);
        features.put("serialize-sable-native-calls", true);
        features.put("narrow-unlockable-recipes-login-sync", true);
        features.put("guard-minecolonies-compat-discovery", true);
        features.put("shorten-sbw-projectile-life", false);
        features.put("spread-sbw-motion-sync", false);
        features.put("narrow-sbw-particle-viewers", false);
        features.put("throttle-sbw-iff-payloads", false);
        features.put("narrow-sbw-vehicle-shoot", false);
        features.put("resync-tacz-gun-state-on-respawn", true);
        return features;
    }

    private static Map<String, IntSetting> modSupportNumbers() {
        Map<String, IntSetting> numbers = new LinkedHashMap<>();
        numbers.put("tree-cutter-node-budget", new IntSetting(0, 0, 65536));
        numbers.put("tree-cutter-time-budget-ms", new IntSetting(0, 0, 60000));
        return numbers;
    }

    private static Map<String, Boolean> kernelFeatures() {
        Map<String, Boolean> features = new LinkedHashMap<>();
        features.put("enforce-unregistered-writes", false);
        features.put("self-timers", true);
        features.put("share-table", true);
        features.put("wait-registry", true);
        features.put("refuse-unregistered-waits", false);
        features.put("degrade-actions", false);
        features.put("wait-actions", false);
        features.put("write-path-guard", true);
        features.put("commit-intents", false);
        features.put("route-unregistered-writes", false);
        features.put("entity-parallel", false);
        features.put("chunk-parallel", false);
        features.put("tick-plan", false);
        features.put("write-version-slots", false);
        features.put("write-owner-grants", false);
        features.put("write-controlled-slot", false);
        features.put("job-graph", false);
        features.put("pipeline-jobs", false);
        features.put("r02-identity-digest", false);
        features.put("world-set-readouts", false);
        features.put("commit-log", false);
        features.put("product-commit", false);
        features.put("safety-net", false);
        features.put("safety-degrade", false);
        features.put("dual-exits", false);
        features.put("plan-feedback", false);
        return features;
    }

    private static Map<String, IntSetting> kernelNumbers() {
        Map<String, IntSetting> numbers = new LinkedHashMap<>();
        numbers.put("self-window-seconds", new IntSetting(600, 600, 86400));
        numbers.put("self-warmup-seconds", new IntSetting(60, 0, 3600));
        numbers.put("scale-entity-budget", new IntSetting(2000, 1, 1_000_000));
        numbers.put("quota-entity-ms", new IntSetting(1000, 0, 1000));
        numbers.put("quota-machine-ms", new IntSetting(50, 0, 1000));
        numbers.put("e-budget-ms", new IntSetting(50, 1, 1000));
        numbers.put("world-share-ms", new IntSetting(8, 1, 1000));
        numbers.put("reserve-ms", new IntSetting(4, 0, 500));
        numbers.put("host-overhead-ms", new IntSetting(2, 0, 500));
        numbers.put("intent-queue-cap", new IntSetting(256, 1, 65536));
        numbers.put("commit-budget", new IntSetting(64, 1, 4096));
        numbers.put("wait-bound-ms", new IntSetting(50, 1, 60000));
        numbers.put("degrade-rollback-ticks", new IntSetting(3, 1, 600));
        numbers.put("wait-rollback-ticks", new IntSetting(3, 1, 600));
        numbers.put("retry-budget", new IntSetting(2, 0, 16));
        numbers.put("worker-count", new IntSetting(0, 0, 32));
        numbers.put("commit-lanes", new IntSetting(0, 0, 16));
        numbers.put("worker-queue-cap", new IntSetting(32, 1, 4096));
        numbers.put("worker-batch-chunks", new IntSetting(4, 1, 64));
        numbers.put("worker-deadline-grace-ms", new IntSetting(0, 0, 1000));
        numbers.put("worker-retry-budget", new IntSetting(1, 0, 2));
        numbers.put("job-queue-cap", new IntSetting(256, 1, 16384));
        numbers.put("commit-ring-cap", new IntSetting(512, 1, 65536));
        numbers.put("plan-history-cap", new IntSetting(8, 1, 64));
        numbers.put("product-schema-version", new IntSetting(-1, -1, 255));
        numbers.put("effect-capacity-bytes", new IntSetting(0, 0, 1 << 30));
        numbers.put("effect-capacity-records", new IntSetting(0, 0, 1 << 20));
        numbers.put("safety-zero-effect-ticks", new IntSetting(100, 1, 6000));
        numbers.put("safety-cascade-cap", new IntSetting(3, 1, 64));
        numbers.put("exit-window-ticks", new IntSetting(20, 1, 6000));
        return numbers;
    }

    private static Map<String, Boolean> journalFeatures() {
        Map<String, Boolean> features = new LinkedHashMap<>();
        features.put("reliable-chunk-save", false);
        return features;
    }

    private static Map<String, IntSetting> journalNumbers() {
        Map<String, IntSetting> numbers = new LinkedHashMap<>();
        numbers.put("journal-interval-seconds", new IntSetting(30, 5, 3600));
        numbers.put("journal-chunks-per-tick", new IntSetting(50, 1, 4096));
        return numbers;
    }

    private PrtsConfigManager() {
    }

    /** @return the configuration directory, resolved against the server working directory */
    public static Path directory() {
        return Paths.get("prts-config");
    }

    /** @return the declared category files, keyed by category name */
    public static Map<String, Entry> entries() {
        return Map.copyOf(ENTRIES);
    }

    /**
     * Generates the missing files, brings the existing ones up to this layout and loads the directory;
     * never throws.
     */
    public static synchronized void ensureAndLoad() {
        Map<String, String> failures = ensure();
        read();
        // read() starts a new problem list, so an upgrade failure is reported after it: the values on disk still apply.
        failures.forEach(PrtsConfigManager::problem);
        loaded = true;
    }

    private static Map<String, String> ensure() {
        Map<String, String> failures = new LinkedHashMap<>();
        UPGRADES.clear();
        try {
            Files.createDirectories(directory());
        } catch (Throwable failure) {
            for (String category : ENTRIES.keySet()) {
                failures.put(category, "directory cannot be created (" + failure
                    + "); the built-in default applies");
            }
            return failures;
        }
        for (Map.Entry<String, Entry> entry : ENTRIES.entrySet()) {
            String category = entry.getKey();
            Path file = directory().resolve(entry.getValue().file());
            try {
                if (!Files.exists(file)) {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, defaults(entry.getValue()), StandardCharsets.UTF_8);
                    continue;
                }
                String current = Files.readString(file, StandardCharsets.UTF_8);
                Upgraded upgraded = upgrade(entry.getValue(), current);
                if (upgraded.detail() == null) {
                    continue;
                }
                Files.writeString(file, upgraded.content(), StandardCharsets.UTF_8);
                UPGRADES.put(category, file + ": " + upgraded.detail());
            } catch (Throwable failure) {
                failures.put(category, "could not be brought up to the layout of this build ("
                    + failure + "); the file is used as it is");
            }
        }
        return failures;
    }

    /** Re-reads {@code prts-config/**} without restarting the process. */
    public static synchronized void reload() {
        read();
        for (Runnable listener : RELOAD_LISTENERS) {
            listener.run();
        }
    }

    /** Registers a callback invoked after a successful configuration reload. */
    public static void addReloadListener(Runnable listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        RELOAD_LISTENERS.addIfAbsent(listener);
    }

    private static final java.util.concurrent.atomic.AtomicInteger REVISION =
        new java.util.concurrent.atomic.AtomicInteger(1);

    /** Monotone counter incremented on every config load/reload for lock-free caller caching. */
    public static int revision() {
        return REVISION.get();
    }

    /** @return true after {@link #ensureAndLoad()} has run */
    public static boolean loaded() {
        return loaded;
    }

    /** @return true when the category is enabled, from its file and its built-in default */
    public static boolean isEnabled(String category) {
        Boolean value = ENABLED.get(category);
        if (value != null) {
            return value;
        }
        Entry entry = ENTRIES.get(category);
        return entry == null || entry.defaultEnabled();
    }

    /** @return the currently resolved switches, in category order */
    public static Map<String, Boolean> snapshot() {
        return Collections.unmodifiableMap(new TreeMap<>(ENABLED));
    }

    /**
     * @return the problems of the last read, keyed by category; a problem is a report, not a failure,
     *     so the affected category keeps its built-in default instead of silently taking effect
     */
    public static Map<String, String> problems() {
        return Collections.unmodifiableMap(new TreeMap<>(PROBLEMS));
    }

    /**
     * @return the files the last {@link #ensureAndLoad()} upgraded, in category order; an upgrade changes
     *     a file an operator owns, so it is named instead of happening quietly
     */
    public static Map<String, String> upgrades() {
        return Collections.unmodifiableMap(new TreeMap<>(UPGRADES));
    }

    /**
     * Resolves one per-feature switch; a feature the file does not mention, or mentions with an
     * unrecognized value, keeps the declared built-in default.
     * @param fallback value used when the last read did not provide the feature
     */
    public static boolean feature(String category, String name, boolean fallback) {
        Map<String, Boolean> features = FEATURES.get(category);
        Boolean value = features == null ? null : features.get(name);
        return value == null ? fallback : value;
    }

    /**
     * Resolves one per-feature switch against its declaration, so a caller cannot drift from the
     * generated file.
     * @throws IllegalArgumentException when the category does not declare the name
     */
    public static boolean feature(String category, String name) {
        Map<String, Boolean> features = FEATURES.get(category);
        Boolean value = features == null ? null : features.get(name);
        if (value != null) {
            return value;
        }
        Entry entry = ENTRIES.get(category);
        Boolean declared = entry == null ? null : entry.features().get(name);
        if (declared == null) {
            throw new IllegalArgumentException("category " + category + " declares no feature " + name);
        }
        return declared;
    }

    /** @return the per-feature switches of one category as last read; empty when it declares none */
    public static Map<String, Boolean> features(String category) {
        Map<String, Boolean> features = FEATURES.get(category);
        return features == null ? Map.of() : features;
    }

    /**
     * Resolves one whole-number setting against its declaration; an operator edit outside the declared
     * range was already clamped and reported by the last read.
     * @throws IllegalArgumentException when the category does not declare the name
     */
    public static int number(String category, String name) {
        Map<String, Integer> numbers = NUMBERS.get(category);
        Integer value = numbers == null ? null : numbers.get(name);
        if (value != null) {
            return value;
        }
        Entry entry = ENTRIES.get(category);
        IntSetting setting = entry == null ? null : entry.numbers().get(name);
        if (setting == null) {
            throw new IllegalArgumentException("category " + category + " declares no setting " + name);
        }
        return setting.defaultValue();
    }

    /** @return the whole-number settings of one category as last read; empty when it declares none */
    public static Map<String, Integer> numbers(String category) {
        Map<String, Integer> numbers = NUMBERS.get(category);
        return numbers == null ? Map.of() : numbers;
    }

    /** @return the generated content of one category file, header and per-key comments included */
    public static String defaults(Entry entry) {
        return renderLayout(entry, String.valueOf(entry.defaultEnabled()), Map.of(), List.of());
    }

    private static String renderLayout(Entry entry, String enabledValue,
                                       Map<String, String> existingFeatures,
                                       List<String> extraTopLevel) {
        StringBuilder builder = new StringBuilder(HEADER)
            .append(entry.comment()).append('\n')
            .append("version: ").append(VERSION).append('\n')
            .append("enabled: ").append(enabledValue).append('\n');
        Map<String, String> declared = declaredEntries(entry);
        if (declared.isEmpty() && existingFeatures.isEmpty()) {
            builder.append("features: {}\n");
        } else {
            builder.append('\n').append("features:\n");
            List<Section> sections = LAYOUTS.get(entry.file());
            Set<String> emitted = new LinkedHashSet<>();
            if (sections != null && !sections.isEmpty()) {
                for (int s = 0; s < sections.size(); s++) {
                    Section sec = sections.get(s);
                    if (s > 0) {
                        builder.append('\n');
                    }
                    builder.append("  # === ").append(sec.title()).append(" ===\n");
                    for (KeyDoc item : sec.items()) {
                        String fallback = declared.get(item.key());
                        if (fallback == null) {
                            continue;
                        }
                        String val = existingFeatures.getOrDefault(item.key(), fallback);
                        if (item.comment() != null && !item.comment().isEmpty()) {
                            builder.append("  # ").append(item.comment()).append('\n');
                        }
                        builder.append("  ").append(item.key()).append(": ").append(val).append('\n');
                        emitted.add(item.key());
                    }
                }
            }
            boolean extraDeclaredHeader = false;
            for (Map.Entry<String, String> item : declared.entrySet()) {
                if (emitted.contains(item.getKey())) {
                    continue;
                }
                if (!extraDeclaredHeader && !emitted.isEmpty()) {
                    builder.append('\n').append("  # === Other Settings ===\n");
                    extraDeclaredHeader = true;
                }
                String val = existingFeatures.getOrDefault(item.getKey(), item.getValue());
                builder.append("  ").append(item.getKey()).append(": ").append(val).append('\n');
                emitted.add(item.getKey());
            }
            boolean customHeader = false;
            for (Map.Entry<String, String> item : existingFeatures.entrySet()) {
                if (emitted.contains(item.getKey())) {
                    continue;
                }
                if (!customHeader) {
                    builder.append('\n').append("  # === Custom / Preserved Keys ===\n");
                    customHeader = true;
                }
                builder.append("  ").append(item.getKey()).append(": ").append(item.getValue()).append('\n');
            }
        }
        if (!extraTopLevel.isEmpty()) {
            builder.append('\n');
            for (String line : extraTopLevel) {
                builder.append(line).append('\n');
            }
        }
        return builder.toString();
    }

    /** @param detail what changed, or null when the file already carries this layout */
    record Upgraded(String content, String detail) {
    }

    private record Edit(int index, List<String> lines) {
    }

    /**
     * Brings one file up to the layout of this build without touching a value the operator set: it
     * reformats pre-v3 layouts once into grouped sections while preserving all operator values and
     * custom blocks, appends newly declared keys, and leaves newer-version files untouched.
     */
    static Upgraded upgrade(Entry entry, String content) {
        List<String> lines = new ArrayList<>(Arrays.asList(content.split("\n", -1)));
        Map<String, Integer> initialKeys = topLevelKeys(lines, 0);
        Integer declared = initialKeys.get("version");
        String currentVersion = declared == null ? null : value(lines.get(declared));
        if (currentVersion != null && isNewerVersion(currentVersion)) {
            return new Upgraded(content, null);
        }

        if ((currentVersion == null || !VERSION.equals(currentVersion)) && LAYOUTS.containsKey(entry.file())) {
            Integer enabledIndex = initialKeys.get("enabled");
            String enabledVal = enabledIndex == null
                ? String.valueOf(entry.defaultEnabled())
                : rawValue(lines.get(enabledIndex));
            Integer featuresIndex = initialKeys.get("features");
            Map<String, String> existingFeatures = featuresIndex == null
                ? Map.of()
                : featureRawEntries(lines, featuresIndex);
            List<String> extraTopLevel = extractExtraTopLevelLines(lines, initialKeys);
            String reformatted = renderLayout(entry, enabledVal, existingFeatures, extraTopLevel);
            if (reformatted.equals(content)) {
                return new Upgraded(content, null);
            }
            int added = 0;
            for (String key : declaredEntries(entry).keySet()) {
                if (!existingFeatures.containsKey(key)) {
                    added++;
                }
            }
            List<String> changes = new ArrayList<>();
            changes.add("version " + (currentVersion == null ? "none" : currentVersion) + " -> " + VERSION);
            changes.add("reformatted layout");
            if (added > 0) {
                changes.add("added " + added + (added == 1 ? " key" : " keys"));
            }
            return new Upgraded(reformatted, String.join(", ", changes));
        }

        String versionChange = null;
        int added = 0;
        boolean headerRefreshed = false;

        List<String> expected = headerLines(entry);
        int headerEnd = 0;
        while (headerEnd < lines.size() && isComment(lines.get(headerEnd))) {
            headerEnd++;
        }
        if (!inOrder(lines.subList(0, headerEnd), expected)) {
            lines.subList(0, headerEnd).clear();
            lines.addAll(0, expected);
            headerRefreshed = true;
        }

        Map<String, Integer> keys = topLevelKeys(lines, headerRefreshed ? expected.size() : headerEnd);
        Integer versionIndex = keys.get("version");
        if (versionIndex != null) {
            String current = value(lines.get(versionIndex));
            if (!VERSION.equals(current)) {
                lines.set(versionIndex, "version: " + VERSION);
                versionChange = "version " + current + " -> " + VERSION;
            }
        }

        List<String> appended = new ArrayList<>();
        if (versionIndex == null) {
            appended.add("# added in v" + VERSION);
            appended.add("version: " + VERSION);
            added++;
        }
        if (keys.get("enabled") == null) {
            appended.add("# added in v" + VERSION);
            appended.add("enabled: " + entry.defaultEnabled());
            added++;
        }

        List<Edit> edits = new ArrayList<>();
        Map<String, String> defaults = declaredEntries(entry);
        Map<String, String> docs = keyDocs(entry);
        Integer featuresIndex = keys.get("features");
        if (featuresIndex == null) {
            appended.add("# added in v" + VERSION);
            if (defaults.isEmpty()) {
                appended.add("features: {}");
                added++;
            } else {
                appended.add("features:");
                for (Map.Entry<String, String> feature : defaults.entrySet()) {
                    String desc = docs.get(feature.getKey());
                    if (desc != null && !desc.isEmpty()) {
                        appended.add("  # " + desc);
                    }
                    appended.add("  " + feature.getKey() + ": " + feature.getValue());
                    added++;
                }
            }
        } else {
            Set<String> present = featureNames(lines, featuresIndex);
            List<String> missing = new ArrayList<>();
            for (Map.Entry<String, String> feature : defaults.entrySet()) {
                if (present.contains(feature.getKey())) {
                    continue;
                }
                String desc = docs.get(feature.getKey());
                missing.add(desc != null && !desc.isEmpty()
                    ? "  # " + desc + " (added in v" + VERSION + ")"
                    : "  # added in v" + VERSION);
                missing.add("  " + feature.getKey() + ": " + feature.getValue());
                added++;
            }
            if (!missing.isEmpty()) {
                if (lines.get(featuresIndex).trim().endsWith("{}")) {
                    // An empty flow mapping carries no block entries, so the header becomes a block.
                    lines.set(featuresIndex, "features:");
                }
                edits.add(new Edit(featuresEnd(lines, featuresIndex), missing));
            }
        }
        if (!appended.isEmpty()) {
            // Without a features line to sit above, everything this build adds ends the file.
            edits.add(new Edit(featuresIndex == null ? endOfFile(lines) : featuresIndex, appended));
        }

        edits.sort(Comparator.comparingInt(Edit::index).reversed());
        for (Edit edit : edits) {
            lines.addAll(edit.index(), edit.lines());
        }

        String upgraded = String.join("\n", lines);
        if (upgraded.equals(content)) {
            return new Upgraded(content, null);
        }
        List<String> changes = new ArrayList<>();
        if (versionChange != null) {
            changes.add(versionChange);
        }
        if (added > 0) {
            changes.add("added " + added + (added == 1 ? " key" : " keys"));
        }
        if (headerRefreshed) {
            changes.add("refreshed header");
        }
        return new Upgraded(upgraded, changes.isEmpty() ? "layout" : String.join(", ", changes));
    }

    private static Map<String, String> keyDocs(Entry entry) {
        Map<String, String> map = new LinkedHashMap<>();
        List<Section> sections = LAYOUTS.get(entry.file());
        if (sections != null) {
            for (Section sec : sections) {
                for (KeyDoc item : sec.items()) {
                    map.put(item.key(), item.comment());
                }
            }
        }
        return map;
    }

    private static Map<String, String> featureRawEntries(List<String> lines, int header) {
        Map<String, String> entries = new LinkedHashMap<>();
        int end = featuresEnd(lines, header);
        for (int index = header + 1; index < end; index++) {
            String trimmed = lines.get(index).trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int colon = trimmed.indexOf(':');
            if (colon > 0) {
                entries.put(trimmed.substring(0, colon).trim(), trimmed.substring(colon + 1).trim());
            }
        }
        return entries;
    }

    private static List<String> extractExtraTopLevelLines(List<String> lines, Map<String, Integer> keys) {
        List<String> extra = new ArrayList<>();
        for (Map.Entry<String, Integer> kv : keys.entrySet()) {
            String key = kv.getKey();
            if ("version".equals(key) || "enabled".equals(key) || "features".equals(key)) {
                continue;
            }
            int start = kv.getValue();
            int end = start + 1;
            while (end < lines.size()) {
                String line = lines.get(end);
                if (isIndented(line) || line.isBlank()) {
                    end++;
                } else {
                    break;
                }
            }
            while (end > start + 1 && lines.get(end - 1).isBlank()) {
                end--;
            }
            if (!extra.isEmpty()) {
                extra.add("");
            }
            for (int i = start; i < end; i++) {
                extra.add(lines.get(i));
            }
        }
        return extra;
    }

    private static String rawValue(String line) {
        String trimmed = line.trim();
        int colon = trimmed.indexOf(':');
        return colon < 0 ? "" : trimmed.substring(colon + 1).trim();
    }

    private static Map<String, String> declaredEntries(Entry entry) {
        Map<String, String> declared = new LinkedHashMap<>();
        entry.features().forEach((name, value) -> declared.put(name, String.valueOf(value)));
        entry.numbers().forEach((name, setting) -> declared.put(name, String.valueOf(setting.defaultValue())));
        return declared;
    }

    private static List<String> headerLines(Entry entry) {
        List<String> lines = new ArrayList<>(
            Arrays.asList((HEADER + entry.comment() + "\n").split("\n", -1)));
        // The split keeps the empty element behind the final newline; it is not a line of the block.
        lines.remove(lines.size() - 1);
        return lines;
    }

    private static Map<String, Integer> topLevelKeys(List<String> lines, int from) {
        Map<String, Integer> keys = new LinkedHashMap<>();
        for (int index = from; index < lines.size(); index++) {
            String line = lines.get(index);
            if (isIndented(line)) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int colon = trimmed.indexOf(':');
            if (colon > 0) {
                keys.putIfAbsent(trimmed.substring(0, colon).trim(), index);
            }
        }
        return keys;
    }

    private static int featuresEnd(List<String> lines, int header) {
        int end = header + 1;
        for (int index = header + 1; index < lines.size(); index++) {
            if (isIndented(lines.get(index))) {
                end = index + 1;
            } else if (!lines.get(index).isBlank()) {
                break;
            }
        }
        return end;
    }

    private static Set<String> featureNames(List<String> lines, int header) {
        Set<String> names = new LinkedHashSet<>();
        int end = featuresEnd(lines, header);
        for (int index = header + 1; index < end; index++) {
            String line = lines.get(index).trim();
            if (line.startsWith("#")) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon > 0) {
                names.add(line.substring(0, colon).trim());
            }
        }
        return names;
    }

    private static int endOfFile(List<String> lines) {
        int last = lines.size() - 1;
        return last >= 0 && lines.get(last).isEmpty() ? last : lines.size();
    }

    private static boolean isComment(String line) {
        String trimmed = line.trim();
        return trimmed.isEmpty() || trimmed.startsWith("#");
    }

    private static boolean isIndented(String line) {
        return !line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t');
    }

    private static boolean inOrder(List<String> block, List<String> expected) {
        int index = 0;
        for (String line : block) {
            if (index < expected.size() && expected.get(index).equals(line)) {
                index++;
            }
        }
        return index == expected.size();
    }

    private static String value(String line) {
        String trimmed = line.trim();
        int colon = trimmed.indexOf(':');
        return colon < 0 ? "" : unquote(trimmed.substring(colon + 1).trim());
    }

    private static boolean isNewerVersion(String declared) {
        try {
            return Integer.parseInt(declared) > Integer.parseInt(VERSION);
        } catch (NumberFormatException notANumber) {
            // A value that is not a number is not a claim about a newer build.
            return false;
        }
    }

    private static void read() {
        ENABLED.clear();
        FEATURES.clear();
        NUMBERS.clear();
        PROBLEMS.clear();
        for (Map.Entry<String, Entry> entry : ENTRIES.entrySet()) {
            ENABLED.put(entry.getKey(), read(entry.getKey(), entry.getValue()));
        }
        REVISION.incrementAndGet();
    }

    private static boolean read(String category, Entry entry) {
        Path file = directory().resolve(entry.file());
        if (!Files.exists(file)) {
            problem(category, "file is missing; the built-in default applies");
            return entry.defaultEnabled();
        }
        String version = null;
        String enabled = null;
        Map<String, Boolean> features = new LinkedHashMap<>();
        Map<String, Integer> numbers = new LinkedHashMap<>();
        try {
            boolean inFeatures = false;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (line.charAt(0) == ' ' || line.charAt(0) == '\t') {
                    if (inFeatures) {
                        readFeature(category, entry, trimmed, features, numbers);
                    }
                    continue;
                }
                inFeatures = false;
                if (trimmed.startsWith("version:")) {
                    version = unquote(trimmed.substring("version:".length()).trim());
                } else if (trimmed.startsWith("enabled:")) {
                    enabled = unquote(trimmed.substring("enabled:".length()).trim());
                } else if (trimmed.startsWith("features:")) {
                    inFeatures = true;
                }
            }
        } catch (Throwable failure) {
            problem(category, "cannot be read (" + failure + "); the built-in default applies");
            return entry.defaultEnabled();
        }
        Map<String, Boolean> resolved = new LinkedHashMap<>();
        entry.features().forEach((name, fallback) -> resolved.put(name, features.getOrDefault(name, fallback)));
        Map<String, Integer> resolvedNumbers = new LinkedHashMap<>();
        entry.numbers().forEach((name, setting) -> resolvedNumbers.put(name,
            numbers.getOrDefault(name, setting.defaultValue())));
        Set<String> declared = new LinkedHashSet<>(entry.features().keySet());
        declared.addAll(entry.numbers().keySet());
        features.keySet().forEach(name -> {
            if (!declared.contains(name)) {
                problem(category, "unknown feature '" + name + "' is ignored");
            }
        });
        numbers.keySet().forEach(name -> {
            if (!declared.contains(name)) {
                problem(category, "unknown feature '" + name + "' is ignored");
            }
        });
        FEATURES.put(category, Collections.unmodifiableMap(resolved));
        NUMBERS.put(category, Collections.unmodifiableMap(resolvedNumbers));
        if (version != null && isNewerVersion(version)) {
            problem(category, "declares version " + version + ", this build writes version " + VERSION
                + "; it was written by a newer build and is left as it is");
        }
        if (enabled == null) {
            problem(category, "no enabled key; the built-in default applies");
            return entry.defaultEnabled();
        }
        if (AUTO.equalsIgnoreCase(enabled)) {
            return entry.defaultEnabled();
        }
        Boolean parsed = parseEnabled(enabled);
        if (parsed == null) {
            problem(category, "unrecognized enabled value '" + enabled + "'; the built-in default applies");
            return entry.defaultEnabled();
        }
        return parsed;
    }

    // Which kind of value a line carries is decided by the declaration, not by its text: a declared
    private static void readFeature(String category, Entry entry, String trimmed,
                                    Map<String, Boolean> features, Map<String, Integer> numbers) {
        int colon = trimmed.indexOf(':');
        if (colon <= 0) {
            problem(category, "cannot read feature line '" + trimmed + "'");
            return;
        }
        String name = trimmed.substring(0, colon).trim();
        String raw = unquote(trimmed.substring(colon + 1).trim());
        IntSetting setting = entry.numbers().get(name);
        if (setting != null) {
            readNumber(category, name, raw, setting, numbers);
            return;
        }
        Boolean value = parseEnabled(raw);
        if (value == null) {
            problem(category, "feature " + name + ": unrecognized value '" + raw
                + "'; the built-in default applies");
            return;
        }
        features.put(name, value);
    }

    private static void readNumber(String category, String name, String raw, IntSetting setting,
                                   Map<String, Integer> numbers) {
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException notANumber) {
            problem(category, "setting " + name + ": '" + raw + "' is not a whole number; the default "
                + setting.defaultValue() + " applies");
            return;
        }
        if (value < setting.min() || value > setting.max()) {
            int clamped = Math.max(setting.min(), Math.min(setting.max(), value));
            problem(category, "setting " + name + ": " + value + " is outside [" + setting.min() + ", "
                + setting.max() + "]; " + clamped + " applies");
            value = clamped;
        }
        numbers.put(name, value);
    }

    private static Boolean parseEnabled(String value) {
        if ("true".equalsIgnoreCase(value) || "on".equalsIgnoreCase(value)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(value) || "off".equalsIgnoreCase(value)) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && (value.charAt(0) == '"' || value.charAt(0) == '\'')
            && value.charAt(value.length() - 1) == value.charAt(0)) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static void problem(String category, String detail) {
        PROBLEMS.merge(category, detail, (first, second) -> first + "; " + second);
    }
}
