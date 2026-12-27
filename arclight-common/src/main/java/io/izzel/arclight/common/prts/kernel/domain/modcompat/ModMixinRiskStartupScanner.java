/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Read-only startup scanner that inspects loaded third-party mod jars for non-client Mixins
 * targeting parallel hot-path vanilla classes and mutating unprotected static state. Never alters
 * bytecode or scheduling tiers; emits at most one concise WARN summary line when parallel mode is
 * active. */
public final class ModMixinRiskStartupScanner {

    /** Descriptor pairing a loaded mod identifier with its archive path. */
    public record ModJarSource(String modId, Path jarPath) {
    }

    /** Single detected hot-path Mixin static-state risk finding. */
    public record RiskFinding(String modId, String mixinClass, String targetClass, String detail) {
    }

    /** Immutable summary of one read-only startup Mixin risk scan. */
    public record ScanReport(int jarsScanned, int hotMixinsChecked, List<RiskFinding> findings,
                             boolean timedOut) {
        public static final ScanReport EMPTY = new ScanReport(0, 0, List.of(), false);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ModMixinRiskStartupScanner.class);
    private static final AtomicBoolean LOGGED_ONCE = new AtomicBoolean();
    private static final long DEFAULT_TIME_BUDGET_NANOS = 1_500_000_000L;
    private static final int MAX_HELPERS_PER_MIXIN = 8;
    private static final int MAX_MODS_IN_SUMMARY = 6;
    private static final Pattern TOML_MIXIN_CONFIG = Pattern.compile("config\\s*=\\s*\"([^\"]+\\.json)\"");

    private static final Set<String> SKIPPED_MOD_IDS = Set.of(
        "minecraft", "neoforge", "arclight", "prts", "mixinextras", "forge", "fml", "java");

    private static final Set<String> HOT_VANILLA_TARGETS = Set.of(
        "net/minecraft/server/level/ServerLevel",
        "net/minecraft/world/level/Level",
        "net/minecraft/world/entity/Entity",
        "net/minecraft/world/entity/LivingEntity",
        "net/minecraft/world/entity/Mob",
        "net/minecraft/world/entity/ai/navigation/PathNavigation",
        "net/minecraft/world/entity/ai/Brain",
        "net/minecraft/world/level/chunk/LevelChunk",
        "net/minecraft/world/level/block/entity/BlockEntity",
        "net/minecraft/server/level/ChunkMap",
        "net/minecraft/server/network/PlayerChunkSender");

    private static final Set<String> UNSAFE_COLLECTION_OWNERS = Set.of(
        "java/util/HashMap", "java/util/LinkedHashMap", "java/util/TreeMap",
        "java/util/IdentityHashMap", "java/util/WeakHashMap", "java/util/EnumMap",
        "java/util/ArrayList", "java/util/LinkedList",
        "java/util/HashSet", "java/util/LinkedHashSet", "java/util/TreeSet",
        "java/util/ArrayDeque",
        "it/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/longs/Long2IntOpenHashMap",
        "it/unimi/dsi/fastutil/longs/LongOpenHashSet",
        "it/unimi/dsi/fastutil/ints/Int2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/objects/Object2IntOpenHashMap",
        "it/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/objects/Object2ObjectArrayMap",
        "it/unimi/dsi/fastutil/objects/Object2BooleanOpenHashMap",
        "it/unimi/dsi/fastutil/objects/ObjectOpenHashSet");

    private static final Set<String> COLLECTION_INTERFACES = Set.of(
        "java/util/Map", "java/util/List", "java/util/Set", "java/util/Collection",
        "java/util/Queue", "java/util/Deque",
        "it/unimi/dsi/fastutil/longs/Long2ObjectMap", "it/unimi/dsi/fastutil/longs/Long2IntMap",
        "it/unimi/dsi/fastutil/longs/LongSet", "it/unimi/dsi/fastutil/ints/Int2ObjectMap");

    private static final Set<String> COLLECTION_MUTATORS = Set.of(
        "put", "putIfAbsent", "putAll", "remove", "clear", "add", "addAll",
        "set", "offer", "poll", "push", "pop", "compute", "computeIfAbsent", "merge", "replace");

    private ModMixinRiskStartupScanner() {
    }

    /** Runs the read-only Mixin risk scan once when parallel execution is enabled and logs at most
     * one concise WARN summary line. Performs zero work when parallel execution is disabled. */
    public static ScanReport scanAndLogOnce(List<ModJarSource> modJars) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return ScanReport.EMPTY;
        }
        if (!LOGGED_ONCE.compareAndSet(false, true)) {
            return ScanReport.EMPTY;
        }
        try {
            ScanReport report = scanJars(modJars, DEFAULT_TIME_BUDGET_NANOS);
            if (!report.findings().isEmpty()) {
                LOGGER.warn(formatSummaryWarning(report));
            }
            return report;
        } catch (Throwable ignored) {
            return ScanReport.EMPTY;
        }
    }

    /** Formats a single concise English warning summarizing detected hot-path Mixin state risks. */
    public static String formatSummaryWarning(ScanReport report) {
        Map<String, Integer> byMod = new LinkedHashMap<>();
        for (RiskFinding f : report.findings()) {
            byMod.merge(f.modId(), 1, Integer::sum);
        }
        StringBuilder mods = new StringBuilder();
        int shown = 0;
        for (Map.Entry<String, Integer> e : byMod.entrySet()) {
            if (shown >= MAX_MODS_IN_SUMMARY) {
                mods.append(", +").append(byMod.size() - shown).append(" more");
                break;
            }
            if (shown > 0) {
                mods.append(", ");
            }
            mods.append(e.getKey()).append('(').append(e.getValue()).append(')');
            shown++;
        }
        return "[PRTS-modcompat] Detected " + report.findings().size()
            + " third-party hot-path Mixin static-state risk(s) across " + byMod.size()
            + " mod(s): " + mods + ". No scheduling was altered automatically; if needed, pin "
            + "affected mods via l0-pinned-mods or l0-pinned-packages in prts-config/mod-topology.yml.";
    }

    /** Scans the provided mod jars within {@code timeBudgetNanos} without side effects or logging. */
    public static ScanReport scanJars(List<ModJarSource> modJars, long timeBudgetNanos) {
        if (modJars == null || modJars.isEmpty()) {
            return ScanReport.EMPTY;
        }
        long budget = timeBudgetNanos > 0L ? timeBudgetNanos : DEFAULT_TIME_BUDGET_NANOS;
        long deadline = System.nanoTime() + budget;
        Set<Path> seenPaths = new HashSet<>();
        List<RiskFinding> findings = new ArrayList<>();
        int jarsScanned = 0;
        int hotMixinsChecked = 0;
        boolean timedOut = false;

        for (ModJarSource src : modJars) {
            if (System.nanoTime() >= deadline) {
                timedOut = true;
                break;
            }
            if (src == null || src.jarPath() == null || src.modId() == null) {
                continue;
            }
            String modId = src.modId().trim().toLowerCase(Locale.ROOT);
            if (modId.isEmpty() || SKIPPED_MOD_IDS.contains(modId)) {
                continue;
            }
            Path path = src.jarPath().toAbsolutePath().normalize();
            if (!seenPaths.add(path) || !Files.isRegularFile(path)) {
                continue;
            }
            String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
            if (!fileName.endsWith(".jar") && !fileName.endsWith(".zip")) {
                continue;
            }
            jarsScanned++;
            hotMixinsChecked += scanSingleJar(modId, path, findings, deadline);
        }
        return new ScanReport(jarsScanned, hotMixinsChecked, List.copyOf(findings), timedOut);
    }

    private static int scanSingleJar(String modId, Path jarPath, List<RiskFinding> findings, long deadline) {
        int checked = 0;
        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            Set<String> configEntries = discoverMixinConfigs(zip);
            if (configEntries.isEmpty()) {
                return 0;
            }
            Map<String, ClassSummary> classCache = new HashMap<>();
            Set<String> visitedMixins = new HashSet<>();
            for (String cfgName : configEntries) {
                if (System.nanoTime() >= deadline) {
                    break;
                }
                List<String> mixinInternals = readMixinConfig(zip, cfgName);
                for (String mixinInternal : mixinInternals) {
                    if (System.nanoTime() >= deadline) {
                        break;
                    }
                    if (!visitedMixins.add(mixinInternal) || isClientClassName(mixinInternal)) {
                        continue;
                    }
                    ClassNode cn = readClassNode(zip, mixinInternal + ".class");
                    if (cn == null || hasClientOnlyAnnotation(cn)) {
                        continue;
                    }
                    List<String> matchedTargets = extractMatchedHotTargets(cn);
                    if (matchedTargets.isEmpty()) {
                        continue;
                    }
                    checked++;
                    String risk = inspectMixinAndHelpers(zip, cn, classCache);
                    if (risk != null) {
                        findings.add(new RiskFinding(
                            modId,
                            mixinInternal.replace('/', '.'),
                            matchedTargets.get(0).replace('/', '.'),
                            risk));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return checked;
    }

    private static Set<String> discoverMixinConfigs(ZipFile zip) {
        Set<String> configs = new LinkedHashSet<>();
        readTomlMixinConfigs(zip, "META-INF/neoforge.mods.toml", configs);
        readTomlMixinConfigs(zip, "META-INF/mods.toml", configs);
        ZipEntry manifest = zip.getEntry("META-INF/MANIFEST.MF");
        if (manifest != null) {
            String text = readEntryText(zip, manifest);
            if (text != null) {
                for (String line : text.replace("\r\n ", "").replace("\n ", "").split("\\R")) {
                    if (line.startsWith("MixinConfigs:")) {
                        String rest = line.substring("MixinConfigs:".length()).trim();
                        for (String part : rest.split(",")) {
                            String trimmed = part.trim();
                            if (!trimmed.isEmpty()) {
                                configs.add(trimmed);
                            }
                        }
                    }
                }
            }
        }
        if (configs.isEmpty()) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                if (!e.isDirectory() && !name.startsWith("META-INF/") && name.endsWith(".json")
                        && name.toLowerCase(Locale.ROOT).contains("mixin")) {
                    configs.add(name);
                }
            }
        }
        return configs;
    }

    private static void readTomlMixinConfigs(ZipFile zip, String entryName, Set<String> out) {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) {
            return;
        }
        String text = readEntryText(zip, entry);
        if (text == null) {
            return;
        }
        Matcher m = TOML_MIXIN_CONFIG.matcher(text);
        while (m.find()) {
            String cfg = m.group(1).trim();
            if (!cfg.isEmpty()) {
                out.add(cfg);
            }
        }
    }

    private static List<String> readMixinConfig(ZipFile zip, String configPath) {
        ZipEntry entry = zip.getEntry(configPath);
        if (entry == null) {
            return List.of();
        }
        String text = readEntryText(zip, entry);
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) {
                return List.of();
            }
            JsonObject obj = parsed.getAsJsonObject();
            String pkg = obj.has("package") && obj.get("package").isJsonPrimitive()
                ? obj.get("package").getAsString().trim()
                : "";
            String pkgInternal = pkg.isEmpty() ? "" : pkg.replace('.', '/') + "/";
            List<String> out = new ArrayList<>();
            appendMixinArray(obj, "mixins", pkgInternal, out);
            appendMixinArray(obj, "server", pkgInternal, out);
            return out;
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static void appendMixinArray(JsonObject obj, String key, String pkgInternal, List<String> out) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return;
        }
        JsonArray arr = obj.getAsJsonArray(key);
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) {
                String raw = el.getAsString().trim();
                if (!raw.isEmpty()) {
                    out.add(pkgInternal + raw.replace('.', '/'));
                }
            }
        }
    }

    private static boolean isClientClassName(String internalName) {
        String lower = internalName.toLowerCase(Locale.ROOT);
        return lower.contains("/client/") || lower.startsWith("client/");
    }

    private static boolean hasClientOnlyAnnotation(ClassNode cn) {
        List<AnnotationNode> anns = new ArrayList<>();
        if (cn.visibleAnnotations != null) {
            anns.addAll(cn.visibleAnnotations);
        }
        if (cn.invisibleAnnotations != null) {
            anns.addAll(cn.invisibleAnnotations);
        }
        for (AnnotationNode an : anns) {
            if (an.desc != null && an.desc.endsWith("/OnlyIn;") && an.values != null) {
                for (int i = 0; i + 1 < an.values.size(); i += 2) {
                    Object v = an.values.get(i + 1);
                    if (v instanceof String[] arr && arr.length == 2 && "CLIENT".equals(arr[1])) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<String> extractMatchedHotTargets(ClassNode cn) {
        List<AnnotationNode> anns = new ArrayList<>();
        if (cn.visibleAnnotations != null) {
            anns.addAll(cn.visibleAnnotations);
        }
        if (cn.invisibleAnnotations != null) {
            anns.addAll(cn.invisibleAnnotations);
        }
        List<String> matched = new ArrayList<>();
        for (AnnotationNode an : anns) {
            if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(an.desc) || an.values == null) {
                continue;
            }
            for (int i = 0; i + 1 < an.values.size(); i += 2) {
                String key = String.valueOf(an.values.get(i));
                Object val = an.values.get(i + 1);
                if ("value".equals(key)) {
                    collectTargetTypes(val, matched);
                } else if ("targets".equals(key)) {
                    collectTargetStrings(val, matched);
                }
            }
        }
        return matched;
    }

    private static void collectTargetTypes(Object val, List<String> out) {
        if (val instanceof Type t) {
            String internal = t.getInternalName();
            if (HOT_VANILLA_TARGETS.contains(internal)) {
                out.add(internal);
            }
        } else if (val instanceof List<?> list) {
            for (Object item : list) {
                collectTargetTypes(item, out);
            }
        }
    }

    private static void collectTargetStrings(Object val, List<String> out) {
        if (val instanceof String s) {
            String internal = s.trim().replace('.', '/');
            if (internal.startsWith("L") && internal.endsWith(";")) {
                internal = internal.substring(1, internal.length() - 1);
            }
            if (HOT_VANILLA_TARGETS.contains(internal)) {
                out.add(internal);
            }
        } else if (val instanceof List<?> list) {
            for (Object item : list) {
                collectTargetStrings(item, out);
            }
        }
    }

    private static final class ClassSummary {
        final Set<String> mutableStaticFields = new HashSet<>();
        final Set<String> unsafeStaticCollections = new HashSet<>();
        final Set<String> unsyncStaticWrites = new HashSet<>();
        final Set<String> unsyncCollectionMutations = new HashSet<>();
        final Set<String> externalStaticWrites = new HashSet<>();
        final Set<String> externalCollectionMutations = new HashSet<>();
        final Set<String> calledHelpers = new LinkedHashSet<>();
    }

    private static String inspectMixinAndHelpers(ZipFile zip, ClassNode mixinNode,
                                                 Map<String, ClassSummary> cache) {
        ClassSummary self = summarizeClass(mixinNode);
        String directRisk = firstRiskOf(self);
        if (directRisk != null) {
            return directRisk;
        }
        int helpersChecked = 0;
        for (String extWrite : self.externalStaticWrites) {
            int sep = extWrite.indexOf('#');
            String owner = extWrite.substring(0, sep);
            String field = extWrite.substring(sep + 1);
            if (isSkippedHelperOwner(owner, mixinNode.name)) {
                continue;
            }
            ClassSummary helper = loadHelperSummary(zip, owner, cache);
            if (helper != null && helper.mutableStaticFields.contains(field)) {
                return owner.replace('/', '.') + ":unsync-putstatic(" + field + ")";
            }
        }
        for (String extMut : self.externalCollectionMutations) {
            int sep = extMut.indexOf('#');
            String owner = extMut.substring(0, sep);
            String field = extMut.substring(sep + 1);
            if (isSkippedHelperOwner(owner, mixinNode.name)) {
                continue;
            }
            ClassSummary helper = loadHelperSummary(zip, owner, cache);
            if (helper != null && helper.unsafeStaticCollections.contains(field)) {
                return owner.replace('/', '.') + ":unsync-static-collection(" + field + ")";
            }
        }
        for (String helperInternal : self.calledHelpers) {
            if (helpersChecked >= MAX_HELPERS_PER_MIXIN) {
                break;
            }
            if (isSkippedHelperOwner(helperInternal, mixinNode.name)) {
                continue;
            }
            ClassSummary helper = loadHelperSummary(zip, helperInternal, cache);
            if (helper == null) {
                continue;
            }
            helpersChecked++;
            String helperRisk = firstRiskOf(helper);
            if (helperRisk != null) {
                return helperInternal.replace('/', '.') + ":" + helperRisk;
            }
        }
        return null;
    }

    private static boolean isSkippedHelperOwner(String owner, String selfName) {
        return owner.equals(selfName)
            || owner.startsWith("java/")
            || owner.startsWith("net/minecraft/")
            || owner.startsWith("net/neoforged/")
            || owner.startsWith("org/spongepowered/")
            || owner.startsWith("io/izzel/arclight/");
    }

    private static ClassSummary loadHelperSummary(ZipFile zip, String helperInternal,
                                                  Map<String, ClassSummary> cache) {
        if (cache.containsKey(helperInternal)) {
            return cache.get(helperInternal);
        }
        ClassNode hcn = readClassNode(zip, helperInternal + ".class");
        ClassSummary summary = hcn == null ? null : summarizeClass(hcn);
        cache.put(helperInternal, summary);
        return summary;
    }

    private static String firstRiskOf(ClassSummary sum) {
        if (!sum.unsyncCollectionMutations.isEmpty()) {
            return "unsync-static-collection(" + sum.unsyncCollectionMutations.iterator().next() + ")";
        }
        if (!sum.unsyncStaticWrites.isEmpty()) {
            return "unsync-putstatic(" + sum.unsyncStaticWrites.iterator().next() + ")";
        }
        return null;
    }

    private static ClassSummary summarizeClass(ClassNode cn) {
        ClassSummary sum = new ClassSummary();
        Set<String> allStaticCollectionTyped = new HashSet<>();
        if (cn.fields != null) {
            for (FieldNode fn : cn.fields) {
                if ((fn.access & Opcodes.ACC_STATIC) == 0 || (fn.access & Opcodes.ACC_SYNTHETIC) != 0) {
                    continue;
                }
                if ((fn.access & Opcodes.ACC_FINAL) == 0) {
                    sum.mutableStaticFields.add(fn.name);
                }
                String desc = fn.desc;
                if (desc != null && desc.startsWith("L") && desc.endsWith(";")) {
                    String owner = desc.substring(1, desc.length() - 1);
                    if (UNSAFE_COLLECTION_OWNERS.contains(owner)) {
                        sum.unsafeStaticCollections.add(fn.name);
                        allStaticCollectionTyped.add(fn.name);
                    } else if (COLLECTION_INTERFACES.contains(owner)) {
                        allStaticCollectionTyped.add(fn.name);
                    }
                }
            }
        }
        if (cn.methods == null) {
            return sum;
        }
        for (MethodNode mn : cn.methods) {
            if ("<clinit>".equals(mn.name)) {
                String lastNew = null;
                boolean wrappedSynchronized = false;
                for (AbstractInsnNode insn : mn.instructions) {
                    if (insn instanceof TypeInsnNode tin && tin.getOpcode() == Opcodes.NEW) {
                        lastNew = tin.desc;
                        wrappedSynchronized = false;
                    } else if (insn instanceof MethodInsnNode min) {
                        if ("java/util/Collections".equals(min.owner) && min.name.startsWith("synchronized")) {
                            wrappedSynchronized = true;
                        } else if (min.owner.contains("Concurrent") || min.owner.contains("CopyOnWrite")) {
                            lastNew = min.owner;
                            wrappedSynchronized = true;
                        } else if (min.name.startsWith("newHash") || min.name.startsWith("newLinked")
                                || min.name.startsWith("newArrayList") || min.name.startsWith("newIdentityHashMap")) {
                            lastNew = "java/util/HashMap";
                            wrappedSynchronized = false;
                        }
                    } else if (insn instanceof FieldInsnNode fin && fin.getOpcode() == Opcodes.PUTSTATIC
                            && cn.name.equals(fin.owner)) {
                        if (!wrappedSynchronized && lastNew != null && UNSAFE_COLLECTION_OWNERS.contains(lastNew)) {
                            sum.unsafeStaticCollections.add(fin.name);
                        }
                        lastNew = null;
                        wrappedSynchronized = false;
                    }
                }
                continue;
            }
            boolean methodSync = (mn.access & Opcodes.ACC_SYNCHRONIZED) != 0;
            boolean hasMonitor = false;
            for (AbstractInsnNode insn : mn.instructions) {
                if (insn.getOpcode() == Opcodes.MONITORENTER) {
                    hasMonitor = true;
                    break;
                }
            }
            boolean synchronizedMethod = methodSync || hasMonitor;
            String lastStaticCollectionOwner = null;
            String lastStaticCollectionRead = null;
            for (AbstractInsnNode insn : mn.instructions) {
                if (insn instanceof FieldInsnNode fin) {
                    if (fin.getOpcode() == Opcodes.PUTSTATIC) {
                        if (!synchronizedMethod) {
                            if (cn.name.equals(fin.owner)) {
                                if (sum.mutableStaticFields.contains(fin.name)) {
                                    sum.unsyncStaticWrites.add(fin.name);
                                }
                            } else {
                                sum.externalStaticWrites.add(fin.owner + "#" + fin.name);
                            }
                        }
                        lastStaticCollectionOwner = null;
                        lastStaticCollectionRead = null;
                    } else if (fin.getOpcode() == Opcodes.GETSTATIC) {
                        if (cn.name.equals(fin.owner)) {
                            if (sum.unsafeStaticCollections.contains(fin.name)
                                    || allStaticCollectionTyped.contains(fin.name)) {
                                lastStaticCollectionOwner = cn.name;
                                lastStaticCollectionRead = fin.name;
                            }
                        } else if (fin.desc != null && fin.desc.startsWith("L") && fin.desc.endsWith(";")) {
                            String fieldType = fin.desc.substring(1, fin.desc.length() - 1);
                            if (UNSAFE_COLLECTION_OWNERS.contains(fieldType)
                                    || COLLECTION_INTERFACES.contains(fieldType)) {
                                lastStaticCollectionOwner = fin.owner;
                                lastStaticCollectionRead = fin.name;
                            }
                        }
                    }
                } else if (insn instanceof MethodInsnNode min) {
                    if (!synchronizedMethod && lastStaticCollectionRead != null
                            && COLLECTION_MUTATORS.contains(min.name)
                            && (UNSAFE_COLLECTION_OWNERS.contains(min.owner)
                                || COLLECTION_INTERFACES.contains(min.owner))) {
                        if (cn.name.equals(lastStaticCollectionOwner)) {
                            if (sum.unsafeStaticCollections.contains(lastStaticCollectionRead)) {
                                sum.unsyncCollectionMutations.add(lastStaticCollectionRead);
                            }
                        } else {
                            sum.externalCollectionMutations.add(
                                lastStaticCollectionOwner + "#" + lastStaticCollectionRead);
                        }
                    }
                    if (!cn.name.equals(min.owner)) {
                        sum.calledHelpers.add(min.owner);
                    }
                }
            }
        }
        return sum;
    }

    private static ClassNode readClassNode(ZipFile zip, String entryPath) {
        ZipEntry entry = zip.getEntry(entryPath);
        if (entry == null) {
            return null;
        }
        try (InputStream in = zip.getInputStream(entry)) {
            ClassNode cn = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return cn;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String readEntryText(ZipFile zip, ZipEntry entry) {
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
