/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import java.net.URL;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** O(1) ClassValue resolver mapping third-party classes to stable mod ids and lane groups, with a
 * curated shared-library whitelist preventing common utility libraries from collapsing unrelated
 * mods into a single lane. */
public final class ModIdentityResolver {

    /** Summary of one merged lane group for lane-collapse diagnostics. */
    public record LaneGroupStats(String groupId, int modCount, List<String> mods,
                                 List<String> mergeEdges) {
    }

    /** Diagnostics snapshot reporting the largest lane group and whether it exceeds the collapse threshold. */
    public record LaneCollapseReport(int totalMods, int totalGroups, double largestModShare,
                                     boolean collapsed, List<LaneGroupStats> topGroups) {
    }

    private static final double DEFAULT_COLLAPSE_THRESHOLD = 0.20d;

    private static final Set<String> SAFE_LIBRARY_PREFIXES = ConcurrentHashMap.newKeySet();
    private record LibraryPolicy(Set<String> mods, Set<String> prefixes) {
    }

    private static volatile LibraryPolicy configured = new LibraryPolicy(Set.of(), Set.of());
    private static final Set<String> SAFE_LIBRARY_MODS = ConcurrentHashMap.newKeySet();

    static {
        Collections.addAll(SAFE_LIBRARY_MODS,
            "minecraft", "neoforge", "forge", "arclight",
            "moonlight", "architectury", "balm", "puzzleslib", "citadel",
            "geckolib", "zeta", "creativecore", "oelib", "modernfix",
            "kotlinforforge", "cloth_config", "bookshelf", "curios", "ferritecore");
        Collections.addAll(SAFE_LIBRARY_PREFIXES,
            "net.minecraft.", "net.neoforged.", "io.izzel.arclight.", "org.bukkit.", "org.spigotmc.",
            "net.mehvahdjukaar.moonlight.", "dev.architectury.", "net.blay09.mods.balm.",
            "fuzs.puzzleslib.", "com.github.alexthe666.citadel.", "software.bernie.geckolib.",
            "org.violetmoon.zeta.", "team.creative.creativecore.", "org.embeddedt.modernfix.");
    }

    private static final ClassValue<String> MOD_ID_CACHE = new ClassValue<>() {
        @Override
        protected String computeValue(Class<?> type) {
            return resolveModIdUncached(type);
        }
    };

    private static final Set<String> OBSERVED_MODS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Set<String>> MERGE_EDGES = new ConcurrentHashMap<>();
    private record LaneGroups(long version, Map<String, String> table) {
    }

    private static volatile LaneGroups laneGroups = new LaneGroups(0L, Map.of());

    private ModIdentityResolver() {
    }

    /** Resolves a stable mod identifier for {@code type} in O(1) after first observation. */
    public static String modIdOf(Class<?> type) {
        if (type == null) {
            return "unknown";
        }
        String id = MOD_ID_CACHE.get(type);
        OBSERVED_MODS.add(id);
        return id;
    }

    /** Resolves the merged L1 lane group id for {@code type}. */
    public static String laneGroupOf(Class<?> type) {
        return laneGroupOfMod(modIdOf(type));
    }

    /** Identifies the immutable group partition used to resolve cached entity lanes. */
    public static long laneVersion() {
        return laneGroups.version;
    }

    /** Resolves the merged L1 lane group id for a mod id. */
    public static String laneGroupOfMod(String modId) {
        if (modId == null || modId.isEmpty()) {
            return "unknown";
        }
        if (!OBSERVED_MODS.contains(modId)) {
            OBSERVED_MODS.add(modId);
        }
        Map<String, String> table = laneGroups.table;
        return table.isEmpty() ? modId : table.getOrDefault(modId, modId);
    }

    /** Whether a class or mod id belongs to the curated stateless/utility shared-library whitelist. */
    public static boolean isWhitelistedSharedLibrary(String modId, String className) {
        LibraryPolicy policy = configured;
        if (modId != null) {
            String id = modId.toLowerCase(Locale.ROOT);
            if (SAFE_LIBRARY_MODS.contains(id) || policy.mods().contains(id)) {
                return true;
            }
        }
        if (className != null) {
            for (String prefix : policy.prefixes()) {
                if (className.startsWith(prefix)) {
                    return true;
                }
            }
            for (String prefix : SAFE_LIBRARY_PREFIXES) {
                if (className.startsWith(prefix)) {
                    return true;
                }
            }
        }
        return false;
    }

    static void replaceConfiguredLibraries(List<String> entries) {
        Set<String> mods = new java.util.HashSet<>();
        Set<String> prefixes = new java.util.HashSet<>();
        for (String entry : entries) {
            if (entry != null && !entry.isBlank()) {
                String value = entry.trim();
                if (value.contains(".")) {
                    prefixes.add(value);
                } else {
                    mods.add(value.toLowerCase(Locale.ROOT));
                }
            }
        }
        configured = new LibraryPolicy(Set.copyOf(mods), Set.copyOf(prefixes));
    }

    /** Adds a safe shared-library mod id or class prefix to prevent unnecessary lane merging. */
    public static void addSafeLibrary(String modIdOrPrefix) {
        if (modIdOrPrefix == null || modIdOrPrefix.isBlank()) {
            return;
        }
        String trimmed = modIdOrPrefix.trim();
        if (trimmed.contains(".")) {
            SAFE_LIBRARY_PREFIXES.add(trimmed);
        } else {
            SAFE_LIBRARY_MODS.add(trimmed.toLowerCase(Locale.ROOT));
        }
    }

    /** Records a stateful cross-mod dependency edge and rebuilds the lane union-find table unless
     * the target is covered by the curated shared-library whitelist. */
    public static boolean recordStatefulCrossModEdge(String callerMod, String targetMod,
                                                     String targetClassName) {
        if (callerMod == null || targetMod == null || callerMod.isEmpty() || targetMod.isEmpty()
            || callerMod.equals(targetMod)) {
            return false;
        }
        if (isWhitelistedSharedLibrary(targetMod, targetClassName)) {
            return false;
        }
        OBSERVED_MODS.add(callerMod);
        OBSERVED_MODS.add(targetMod);
        String a = callerMod.compareTo(targetMod) <= 0 ? callerMod : targetMod;
        String b = callerMod.compareTo(targetMod) <= 0 ? targetMod : callerMod;
        boolean added = MERGE_EDGES.computeIfAbsent(a, ignored -> ConcurrentHashMap.newKeySet()).add(b);
        if (added) {
            rebuildGroupTable();
        }
        return added;
    }

    /** Produces a diagnostics report flagging any lane group whose mod share exceeds the threshold. */
    public static LaneCollapseReport laneCollapseReport(double collapseThreshold) {
        double threshold = collapseThreshold > 0.0d ? collapseThreshold : DEFAULT_COLLAPSE_THRESHOLD;
        Map<String, String> groups = laneGroups.table;
        Map<String, List<String>> members = new HashMap<>();
        for (String mod : OBSERVED_MODS) {
            if ("minecraft".equals(mod) || "arclight".equals(mod) || "neoforge".equals(mod)) {
                continue;
            }
            String group = groups.getOrDefault(mod, mod);
            members.computeIfAbsent(group, ignored -> new ArrayList<>()).add(mod);
        }
        int totalMods = 0;
        List<LaneGroupStats> stats = new ArrayList<>(members.size());
        for (Map.Entry<String, List<String>> entry : members.entrySet()) {
            List<String> mods = entry.getValue();
            Collections.sort(mods);
            totalMods += mods.size();
            List<String> edges = new ArrayList<>();
            for (String m : mods) {
                Set<String> targets = MERGE_EDGES.get(m);
                if (targets != null) {
                    for (String t : targets) {
                        edges.add(m + "<->" + t);
                    }
                }
            }
            Collections.sort(edges);
            stats.add(new LaneGroupStats(entry.getKey(), mods.size(), List.copyOf(mods), List.copyOf(edges)));
        }
        stats.sort(Comparator.comparingInt(LaneGroupStats::modCount).reversed()
            .thenComparing(LaneGroupStats::groupId));
        double largestShare = totalMods == 0 || stats.isEmpty()
            ? 0.0d : (double) stats.get(0).modCount() / (double) totalMods;
        List<LaneGroupStats> top = stats.size() > 8 ? List.copyOf(stats.subList(0, 8)) : List.copyOf(stats);
        boolean collapsed = totalMods >= 5 && stats.get(0).modCount() > 1 && largestShare > threshold;
        return new LaneCollapseReport(totalMods, stats.size(), largestShare, collapsed, top);
    }

    /** Resets dynamic merge edges and observed mod telemetry (intended for tests). */
    public static synchronized void resetForTests() {
        OBSERVED_MODS.clear();
        MERGE_EDGES.clear();
        laneGroups = new LaneGroups(laneGroups.version + 1L, Map.of());
    }

    // A slower rebuild must not publish an older partition after another writer merged lanes.
    private static synchronized void rebuildGroupTable() {
        Map<String, String> parent = new HashMap<>();
        for (String mod : OBSERVED_MODS) {
            parent.put(mod, mod);
        }
        for (Map.Entry<String, Set<String>> entry : MERGE_EDGES.entrySet()) {
            String a = entry.getKey();
            parent.putIfAbsent(a, a);
            for (String b : entry.getValue()) {
                parent.putIfAbsent(b, b);
                union(parent, a, b);
            }
        }
        Map<String, String> resolved = new HashMap<>(parent.size() * 2);
        for (String mod : parent.keySet()) {
            resolved.put(mod, find(parent, mod));
        }
        laneGroups = new LaneGroups(laneGroups.version + 1L, Map.copyOf(resolved));
    }

    private static String find(Map<String, String> parent, String x) {
        String r = x;
        while (!r.equals(parent.get(r))) {
            r = parent.get(r);
        }
        String cur = x;
        while (!cur.equals(r)) {
            String next = parent.get(cur);
            parent.put(cur, r);
            cur = next;
        }
        return r;
    }

    private static void union(Map<String, String> parent, String a, String b) {
        String ra = find(parent, a);
        String rb = find(parent, b);
        if (ra.equals(rb)) {
            return;
        }
        if (ra.compareTo(rb) < 0) {
            parent.put(rb, ra);
        } else {
            parent.put(ra, rb);
        }
    }

    private static String resolveModIdUncached(Class<?> type) {
        String name = type.getName();
        if (name.startsWith("net.minecraft.")) {
            return "minecraft";
        }
        if (name.startsWith("io.izzel.arclight.")) {
            return "arclight";
        }
        if (name.startsWith("net.neoforged.")) {
            return "neoforge";
        }
        Module mod = type.getModule();
        if (mod != null && mod.isNamed()) {
            String moduleName = sanitizeId(mod.getName());
            if (!moduleName.isEmpty() && !moduleName.startsWith("java") && !moduleName.startsWith("jdk")) {
                return moduleName;
            }
        }
        try {
            CodeSource cs = type.getProtectionDomain() != null ? type.getProtectionDomain().getCodeSource() : null;
            URL loc = cs != null ? cs.getLocation() : null;
            if (loc != null) {
                String path = loc.getPath();
                int slash = path.lastIndexOf('/');
                String file = slash >= 0 ? path.substring(slash + 1) : path;
                if (file.endsWith(".jar")) {
                    String stem = extractJarModStem(file);
                    if (!stem.isEmpty()) {
                        return stem;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return packageKey(name);
    }

    private static String extractJarModStem(String jarName) {
        String base = jarName.substring(0, jarName.length() - 4).toLowerCase(Locale.ROOT);
        int cut = base.length();
        for (int i = 1; i < base.length(); i++) {
            char c = base.charAt(i);
            if ((c == '-' || c == '_') && i + 1 < base.length() && Character.isDigit(base.charAt(i + 1))) {
                cut = i;
                break;
            }
            if (c == '-' && (base.startsWith("-neoforge", i) || base.startsWith("-forge", i)
                || base.startsWith("-mc", i) || base.startsWith("-v", i))) {
                cut = i;
                break;
            }
        }
        return sanitizeId(base.substring(0, cut));
    }

    private static String packageKey(String className) {
        int d1 = className.indexOf('.');
        if (d1 < 0) {
            return sanitizeId(className);
        }
        int d2 = className.indexOf('.', d1 + 1);
        if (d2 < 0) {
            return sanitizeId(className.substring(0, d1));
        }
        String first = className.substring(0, d1);
        String second = className.substring(d1 + 1, d2);
        if ("com".equals(first) || "net".equals(first) || "org".equals(first)
            || "io".equals(first) || "dev".equals(first) || "me".equals(first)) {
            int d3 = className.indexOf('.', d2 + 1);
            if (d3 > d2 + 1) {
                return sanitizeId(second + "." + className.substring(d2 + 1, d3));
            }
            return sanitizeId(second);
        }
        return sanitizeId(first + "." + second);
    }

    private static String sanitizeId(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
