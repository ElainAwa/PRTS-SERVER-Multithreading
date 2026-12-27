/* SPDX-License-Identifier: GPL-3.0-or-later */
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.SimpleVerifier;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Offline ASM manifest extractor and bytecode verifier:
 *  1. {@code manifest <prtsJar> <outJson>}: extracts all NeoForge-side Mixin configs and class-level
 *     metadata directly from {@code common.jar} inside the production PRTS jar.
 *  2. {@code verify <manifestJson> <runtimeAuditJson> <mixinOutDir> <prtsJar> <librariesDir> <modsDirOrDash> <outJson>}:
 *     enforces {@code .mixin.out} export presence, weave-trace presence, and pure-bytecode
 *     {@link SimpleVerifier} StackMapTable/type verification (zero {@code Class.forName}).
 */
public final class ManifestAndVerifyTool {

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String PSEUDO_DESC = "Lorg/spongepowered/asm/mixin/Pseudo;";
    private static final String ONLY_IN_PLATFORM_DESC =
        "Lio/izzel/arclight/common/mod/mixins/annotation/OnlyInPlatform;";
    private static final String LOAD_IF_MOD_DESC =
        "Lio/izzel/arclight/common/mod/mixins/annotation/LoadIfMod;";
    private static final String MIXIN_MERGED_DESC =
        "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final Set<String> INJECTOR_DESCS = Set.of(
        "Lorg/spongepowered/asm/mixin/injection/Inject;",
        "Lorg/spongepowered/asm/mixin/injection/Redirect;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyArg;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;",
        "Lorg/spongepowered/asm/mixin/Overwrite;",
        "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;",
        "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;",
        "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;",
        "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;"
    );

    private static final Set<String> PREAPPLY_ASM_HOOK_TARGETS = Set.of(
        "net.minecraft.world.entity.monster.Creeper",
        "com.simibubi.create.content.trains.bogey.AbstractBogeyBlock",
        "com.simibubi.create.content.trains.track.TrackBlock",
        "com.simibubi.create.content.trains.station.StationBlock",
        "com.simibubi.create.content.trains.station.GlobalStation",
        "com.simibubi.create.content.trains.entity.CarriageContraptionEntity"
    );

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Usage: ManifestAndVerifyTool <manifest|verify|preflight> ...");
            System.exit(2);
        }
        switch (args[0]) {
            case "manifest" -> {
                if (args.length != 3) {
                    System.err.println("Usage: manifest <prtsJar> <outJson>");
                    System.exit(2);
                }
                runManifest(Path.of(args[1]), Path.of(args[2]));
            }
            case "verify" -> {
                if (args.length != 8) {
                    System.err.println("Usage: verify <manifestJson> <runtimeAuditJson> <mixinOutDir> <prtsJar> <librariesDir> <modsDirOrDash> <outJson>");
                    System.exit(2);
                }
                runVerify(
                    Path.of(args[1]),
                    Path.of(args[2]),
                    Path.of(args[3]),
                    Path.of(args[4]),
                    Path.of(args[5]),
                    "-".equals(args[6]) ? null : Path.of(args[6]),
                    Path.of(args[7]));
            }
            case "preflight" -> {
                if (args.length != 6) {
                    System.err.println("Usage: preflight <manifestJson> <prtsJar> <librariesDir> <modsDirOrDash> <outJson>");
                    System.exit(2);
                }
                runPreflight(
                    Path.of(args[1]),
                    Path.of(args[2]),
                    Path.of(args[3]),
                    "-".equals(args[4]) ? null : Path.of(args[4]),
                    Path.of(args[5]));
            }
            default -> {
                System.err.println("Unknown mode: " + args[0]);
                System.exit(2);
            }
        }
    }

    private static Path extractCommonJar(Path prtsJar) throws IOException {
        Path tmp = Files.createTempFile("prts-common-", ".jar");
        tmp.toFile().deleteOnExit();
        try (JarFile outer = new JarFile(prtsJar.toFile())) {
            JarEntry common = outer.getJarEntry("common.jar");
            if (common == null) {
                throw new IOException("common.jar not found inside " + prtsJar);
            }
            try (InputStream in = outer.getInputStream(common)) {
                Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return tmp;
    }

    @SuppressWarnings("unchecked")
    private static void runManifest(Path prtsJar, Path outJson) throws Exception {
        Path commonJarPath = extractCommonJar(prtsJar);
        try (JarFile commonJar = new JarFile(commonJarPath.toFile())) {
            List<String> configNames = new ArrayList<>();
            Enumeration<JarEntry> entries = commonJar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.contains("/") && name.endsWith(".json") && name.contains("mixin")
                        && !name.equals("mixins.arclight.fabric.json")
                        && !name.equals("mixins.arclight.vanilla.json")
                        && !name.equals("mixins.arclight.forge.json")) {
                    configNames.add(name);
                }
            }
            Collections.sort(configNames);

            List<Map<String, Object>> configSummaries = new ArrayList<>();
            List<Map<String, Object>> mixinEntries = new ArrayList<>();

            for (String cfgName : configNames) {
                JarEntry je = commonJar.getJarEntry(cfgName);
                String raw = readUtf8(commonJar.getInputStream(je));
                Map<String, Object> cfg = (Map<String, Object>) MiniJson.parse(raw);
                String pkg = str(cfg.get("package"));
                String plugin = str(cfg.get("plugin"));
                boolean prtsPlugin = "io.izzel.arclight.common.prts.PrtsMixinPlugin".equals(plugin);
                boolean railwaysConfig = "mixins.arclight.railways.json".equals(cfgName);

                int countInCfg = 0;
                for (String section : List.of("mixins", "server", "client")) {
                    Object listObj = cfg.get(section);
                    if (!(listObj instanceof List<?> list)) {
                        continue;
                    }
                    for (Object item : list) {
                        String rel = String.valueOf(item).replace('/', '.');
                        String fullClass = pkg.isEmpty() ? rel : pkg + "." + rel;
                        countInCfg++;
                        Map<String, Object> entry = inspectMixinClass(
                            commonJar, cfgName, section, plugin, prtsPlugin, railwaysConfig, fullClass);
                        mixinEntries.add(entry);
                    }
                }
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("config", cfgName);
                summary.put("package", pkg);
                summary.put("plugin", plugin);
                summary.put("count", countInCfg);
                configSummaries.add(summary);
            }

            Map<String, Object> root = new LinkedHashMap<>();
            root.put("jar", prtsJar.toString());
            root.put("configCount", configSummaries.size());
            root.put("mixinCount", mixinEntries.size());
            root.put("configs", configSummaries);
            root.put("mixins", mixinEntries);
            Files.createDirectories(outJson.toAbsolutePath().getParent());
            Files.writeString(outJson, MiniJson.stringify(root), StandardCharsets.UTF_8);
            System.out.println("MANIFEST_OK configs=" + configSummaries.size()
                + " mixins=" + mixinEntries.size() + " out=" + outJson);
        } finally {
            Files.deleteIfExists(commonJarPath);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> inspectMixinClass(
            JarFile commonJar, String cfgName, String section, String plugin,
            boolean prtsPlugin, boolean railwaysConfig, String mixinClass) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("config", cfgName);
        out.put("section", section);
        out.put("plugin", plugin);
        out.put("prtsPlugin", prtsPlugin);
        out.put("railwaysConfig", railwaysConfig);
        out.put("mixinClass", mixinClass);

        String entryName = mixinClass.replace('.', '/') + ".class";
        JarEntry je = commonJar.getJarEntry(entryName);
        if (je == null) {
            out.put("classFound", false);
            out.put("targets", List.of());
            out.put("pseudo", false);
            out.put("platforms", List.of());
            out.put("loadIfModCondition", "");
            out.put("loadIfModIds", List.of());
            out.put("interfaces", List.of());
            out.put("hasLambdaTarget", false);
            out.put("lambdaTargets", List.of());
            return out;
        }
        byte[] bytes = readAllBytes(commonJar.getInputStream(je));
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        Set<String> targets = new LinkedHashSet<>();
        boolean pseudo = false;
        List<String> platforms = new ArrayList<>();
        String loadIfCond = "";
        List<String> loadIfMods = new ArrayList<>();

        List<AnnotationNode> allAnns = new ArrayList<>();
        if (cn.visibleAnnotations != null) allAnns.addAll(cn.visibleAnnotations);
        if (cn.invisibleAnnotations != null) allAnns.addAll(cn.invisibleAnnotations);

        for (AnnotationNode ann : allAnns) {
            if (MIXIN_DESC.equals(ann.desc) && ann.values != null) {
                for (int i = 0; i < ann.values.size(); i += 2) {
                    String key = String.valueOf(ann.values.get(i));
                    Object val = ann.values.get(i + 1);
                    if ("value".equals(key) && val instanceof List<?> vals) {
                        for (Object v : vals) {
                            if (v instanceof Type t) {
                                targets.add(normalizeClassName(t.getClassName()));
                            }
                        }
                    } else if ("targets".equals(key) && val instanceof List<?> vals) {
                        for (Object v : vals) {
                            targets.add(normalizeClassName(String.valueOf(v)));
                        }
                    }
                }
            } else if (PSEUDO_DESC.equals(ann.desc)) {
                pseudo = true;
            } else if (ONLY_IN_PLATFORM_DESC.equals(ann.desc) && ann.values != null) {
                for (int i = 0; i < ann.values.size(); i += 2) {
                    if ("value".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof List<?> vals) {
                        for (Object v : vals) {
                            if (v instanceof String[] enumVal && enumVal.length == 2) {
                                platforms.add(enumVal[1]);
                            }
                        }
                    }
                }
            } else if (LOAD_IF_MOD_DESC.equals(ann.desc) && ann.values != null) {
                for (int i = 0; i < ann.values.size(); i += 2) {
                    String key = String.valueOf(ann.values.get(i));
                    Object val = ann.values.get(i + 1);
                    if ("condition".equals(key) && val instanceof String[] enumVal && enumVal.length == 2) {
                        loadIfCond = enumVal[1];
                    } else if ("modid".equals(key) && val instanceof List<?> vals) {
                        for (Object v : vals) {
                            loadIfMods.add(String.valueOf(v));
                        }
                    }
                }
            }
        }

        List<String> lambdaTargets = new ArrayList<>();
        if (cn.methods != null) {
            for (MethodNode mn : cn.methods) {
                List<AnnotationNode> mAnns = new ArrayList<>();
                if (mn.visibleAnnotations != null) mAnns.addAll(mn.visibleAnnotations);
                if (mn.invisibleAnnotations != null) mAnns.addAll(mn.invisibleAnnotations);
                for (AnnotationNode ann : mAnns) {
                    if (INJECTOR_DESCS.contains(ann.desc) && ann.values != null) {
                        for (int i = 0; i < ann.values.size(); i += 2) {
                            if ("method".equals(ann.values.get(i))) {
                                Object val = ann.values.get(i + 1);
                                if (val instanceof List<?> vals) {
                                    for (Object v : vals) {
                                        String m = String.valueOf(v);
                                        if (m.contains("lambda$")) {
                                            lambdaTargets.add(m);
                                        }
                                    }
                                } else if (val instanceof String m && m.contains("lambda$")) {
                                    lambdaTargets.add(m);
                                }
                            }
                        }
                    }
                }
            }
        }

        List<String> ifaces = new ArrayList<>();
        if (cn.interfaces != null) {
            for (String iface : cn.interfaces) {
                ifaces.add(iface.replace('/', '.'));
            }
        }

        boolean emptyStub = ifaces.isEmpty()
            && (cn.fields == null || cn.fields.stream().allMatch(ManifestAndVerifyTool::isShadowOnlyField))
            && (cn.methods == null || cn.methods.stream().allMatch(mn ->
                "<init>".equals(mn.name) || "<clinit>".equals(mn.name) || isShadowOnlyMethod(mn)));

        out.put("classFound", true);
        out.put("targets", new ArrayList<>(targets));
        out.put("pseudo", pseudo);
        out.put("platforms", platforms);
        out.put("loadIfModCondition", loadIfCond);
        out.put("loadIfModIds", loadIfMods);
        out.put("interfaces", ifaces);
        out.put("emptyStub", emptyStub);
        out.put("hasLambdaTarget", !lambdaTargets.isEmpty());
        out.put("lambdaTargets", lambdaTargets);
        return out;
    }

    private static boolean isShadowOnlyField(org.objectweb.asm.tree.FieldNode fn) {
        return hasAnnotationDesc(fn.visibleAnnotations, fn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;");
    }

    private static boolean isShadowOnlyMethod(MethodNode mn) {
        boolean shadow = hasAnnotationDesc(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;");
        if (!shadow) return false;
        for (String inj : INJECTOR_DESCS) {
            if (hasAnnotationDesc(mn.visibleAnnotations, mn.invisibleAnnotations, inj)) return false;
        }
        return !hasAnnotationDesc(mn.visibleAnnotations, mn.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Overwrite;");
    }

    private static boolean hasAnnotationDesc(List<AnnotationNode> vis, List<AnnotationNode> invis, String desc) {
        if (vis != null) {
            for (AnnotationNode a : vis) if (desc.equals(a.desc)) return true;
        }
        if (invis != null) {
            for (AnnotationNode a : invis) if (desc.equals(a.desc)) return true;
        }
        return false;
    }

    private static String normalizeClassName(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("L") && s.endsWith(";")) {
            s = s.substring(1, s.length() - 1);
        }
        return s.replace('/', '.');
    }

    @SuppressWarnings("unchecked")
    private static void runVerify(
            Path manifestJson, Path runtimeAuditJson, Path mixinOutDir,
            Path prtsJar, Path librariesDir, Path modsDir, Path outJson) throws Exception {
        Map<String, Object> manifest = (Map<String, Object>) MiniJson.parse(
            Files.readString(manifestJson, StandardCharsets.UTF_8));
        Map<String, Object> runtime = (Map<String, Object>) MiniJson.parse(
            Files.readString(runtimeAuditJson, StandardCharsets.UTF_8));

        Map<String, List<String>> expectedInterfacesByTarget = new HashMap<>();
        Map<String, Boolean> allEmptyStubByTarget = new HashMap<>();
        for (Object obj : (List<?>) manifest.get("mixins")) {
            Map<String, Object> m = (Map<String, Object>) obj;
            boolean emptyStub = Boolean.TRUE.equals(m.get("emptyStub"));
            List<?> ifaces = (List<?>) m.get("interfaces");
            for (Object t : (List<?>) m.get("targets")) {
                String tName = String.valueOf(t);
                allEmptyStubByTarget.merge(tName, emptyStub, (a, b) -> a && b);
                if (ifaces != null && !ifaces.isEmpty()) {
                    List<String> acc = expectedInterfacesByTarget.computeIfAbsent(
                        tName, ignored -> new ArrayList<>());
                    for (Object iface : ifaces) {
                        acc.add(String.valueOf(iface).replace('.', '/'));
                    }
                }
            }
        }

        Map<String, String> guardSkipped = new HashMap<>();
        Object gsObj = runtime.get("guardSkippedMixins");
        if (gsObj instanceof Map<?, ?> gsMap) {
            for (Map.Entry<?, ?> e : gsMap.entrySet()) {
                guardSkipped.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
            }
        }

        // Index exported .mixin.out files by internal class name.
        Map<String, Path> exportedFiles = indexExportedClasses(mixinOutDir);

        Path commonJarPath = extractCommonJar(prtsJar);
        try {
            BytecodeHierarchyIndex index = new BytecodeHierarchyIndex(
                exportedFiles, commonJarPath, prtsJar, librariesDir, modsDir);
            try {
            PureBytecodeSimpleVerifier verifier = new PureBytecodeSimpleVerifier(index);

            List<Map<String, Object>> targets = (List<Map<String, Object>>) runtime.get("targets");
            int checked = 0;
            int exportFound = 0;
            int missingExport = 0;
            int noWeaveTrace = 0;
            int asmMethodsChecked = 0;
            int asmHardFailures = 0;
            int asmExternalWarnings = 0;
            List<Map<String, Object>> failures = new ArrayList<>();
            List<Map<String, Object>> warnings = new ArrayList<>();

            for (Map<String, Object> t : targets) {
                String targetClass = String.valueOf(t.get("targetClass"));
                List<?> mixins = (List<?>) t.get("mixins");
                // Skip export expectation ONLY if every MUST_APPLY mixin targeting this class was skipped by guard.
                boolean allGuardSkipped = mixins != null && !mixins.isEmpty();
                if (allGuardSkipped) {
                    for (Object m : mixins) {
                        if (!guardSkipped.containsKey(String.valueOf(m))) {
                            allGuardSkipped = false;
                            break;
                        }
                    }
                }
                if (allGuardSkipped) {
                    continue;
                }
                checked++;
                String internalName = targetClass.replace('.', '/');
                Path exported = exportedFiles.get(internalName);
                if (exported == null || !Files.exists(exported)) {
                    missingExport++;
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("targetClass", targetClass);
                    f.put("reason", "UNTRANSFORMED_TARGET");
                    f.put("detail", "No exported .class found in .mixin.out for MUST_LOAD target");
                    failures.add(f);
                    continue;
                }
                exportFound++;
                byte[] bytes = Files.readAllBytes(exported);
                ClassNode cn = new ClassNode();
                new ClassReader(bytes).accept(cn, ClassReader.EXPAND_FRAMES);

                if (!hasWeaveTrace(cn, targetClass, expectedInterfacesByTarget.get(targetClass),
                        Boolean.TRUE.equals(allEmptyStubByTarget.get(targetClass)))) {
                    noWeaveTrace++;
                    Map<String, Object> w = new LinkedHashMap<>();
                    w.put("targetClass", targetClass);
                    w.put("reason", "NO_EXPLICIT_WEAVE_MARKER");
                    w.put("detail", "Exported by Mixin but no @MixinMerged, synthetic bridge member, or expected Mixin interface detected");
                    warnings.add(w);
                }

                for (MethodNode mn : cn.methods) {
                    if ((mn.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                        continue;
                    }
                    asmMethodsChecked++;
                    verifier.resetUnknownTypes();
                    try {
                        Analyzer<BasicValue> analyzer = new Analyzer<>(verifier);
                        analyzer.analyze(cn.name, mn);
                    } catch (AnalyzerException ex) {
                        String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                        boolean unknownTypeOnly = !verifier.unknownTypes().isEmpty()
                            && isPureUnknownTypeMismatch(msg, verifier.unknownTypes());
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("targetClass", targetClass);
                        item.put("method", mn.name + mn.desc);
                        item.put("reason", unknownTypeOnly ? "ASM_UNKNOWN_EXTERNAL_TYPE" : "ASM_VERIFY_ERROR");
                        item.put("detail", msg);
                        if (!verifier.unknownTypes().isEmpty()) {
                            item.put("unknownTypes", new ArrayList<>(verifier.unknownTypes()));
                        }
                        if (unknownTypeOnly) {
                            asmExternalWarnings++;
                            warnings.add(item);
                        } else {
                            asmHardFailures++;
                            failures.add(item);
                        }
                    } catch (Throwable ex) {
                        asmHardFailures++;
                        Map<String, Object> f = new LinkedHashMap<>();
                        f.put("targetClass", targetClass);
                        f.put("method", mn.name + mn.desc);
                        f.put("reason", "ASM_ANALYZER_EXCEPTION");
                        f.put("detail", ex.toString());
                        failures.add(f);
                    }
                }
            }

            Map<String, Object> report = new LinkedHashMap<>();
            report.put("exportedTotalInMixinOut", exportedFiles.size());
            report.put("checkedMustLoadTargets", checked);
            report.put("exportFoundCount", exportFound);
            report.put("missingExportCount", missingExport);
            report.put("noWeaveTraceCount", noWeaveTrace);
            report.put("asmMethodsChecked", asmMethodsChecked);
            report.put("asmHardFailureCount", asmHardFailures);
            report.put("asmExternalWarningCount", asmExternalWarnings);
            report.put("failures", failures);
            report.put("warnings", warnings);

            Files.createDirectories(outJson.toAbsolutePath().getParent());
            Files.writeString(outJson, MiniJson.stringify(report), StandardCharsets.UTF_8);
            System.out.println("VERIFY_OK checked=" + checked
                + " exportFound=" + exportFound
                + " missingExport=" + missingExport
                + " noWeaveTrace=" + noWeaveTrace
                + " methods=" + asmMethodsChecked
                + " asmHardFail=" + asmHardFailures
                + " asmExtWarn=" + asmExternalWarnings);
            } finally {
                index.close();
            }
        } finally {
            Files.deleteIfExists(commonJarPath);
        }
    }

    private static boolean isPureUnknownTypeMismatch(String msg, Set<String> unknownTypes) {
        if (msg == null) return false;
        for (String u : unknownTypes) {
            if (msg.contains(u) || msg.contains(u.replace('/', '.'))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasWeaveTrace(ClassNode cn, String targetClass,
                                         List<String> expectedInterfaces, boolean allEmptyStub) {
        if (PREAPPLY_ASM_HOOK_TARGETS.contains(targetClass) || allEmptyStub) {
            return true;
        }
        if (cn.methods != null) {
            for (MethodNode mn : cn.methods) {
                if (hasAnnotation(mn.visibleAnnotations, MIXIN_MERGED_DESC)
                        || hasAnnotation(mn.invisibleAnnotations, MIXIN_MERGED_DESC)) {
                    return true;
                }
                if (mn.name.contains("$") && (mn.name.startsWith("handler$") || mn.name.startsWith("redirect$")
                        || mn.name.startsWith("wrapOperation$") || mn.name.startsWith("wrapMethod$")
                        || mn.name.startsWith("modify") || mn.name.startsWith("arclight$")
                        || mn.name.startsWith("prts$") || mn.name.startsWith("bridge$")
                        || mn.name.startsWith("mixin$"))) {
                    return true;
                }
            }
        }
        if (cn.fields != null) {
            for (FieldNode fn : cn.fields) {
                if (hasAnnotation(fn.visibleAnnotations, MIXIN_MERGED_DESC)
                        || hasAnnotation(fn.invisibleAnnotations, MIXIN_MERGED_DESC)
                        || fn.name.startsWith("prts$") || fn.name.startsWith("arclight$")) {
                    return true;
                }
            }
        }
        if (expectedInterfaces != null && cn.interfaces != null) {
            for (String exp : expectedInterfaces) {
                if (cn.interfaces.contains(exp)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Offline millisecond-grade static preflight reusing BytecodeHierarchyIndex (incl. Jar-in-Jar)
     * and PRTS's own ModMixinCompatibilityGuard.checkCompatibility, plus full Lambda target audit. */
    @SuppressWarnings("unchecked")
    private static void runPreflight(
            Path manifestJson, Path prtsJar, Path librariesDir, Path modsDir, Path outJson) throws Exception {
        long t0 = System.nanoTime();
        Map<String, Object> manifest = (Map<String, Object>) MiniJson.parse(
            Files.readString(manifestJson, StandardCharsets.UTF_8));
        Set<String> installedMods = scanInstalledModIds(modsDir);
        Path commonJarPath = extractCommonJar(prtsJar);
        try {
            BytecodeHierarchyIndex index = new BytecodeHierarchyIndex(
                Collections.emptyMap(), commonJarPath, prtsJar, librariesDir, modsDir);
            try (JarFile commonJar = new JarFile(commonJarPath.toFile());
                 java.net.URLClassLoader guardLoader = new java.net.URLClassLoader(
                     new java.net.URL[]{commonJarPath.toUri().toURL()},
                     ManifestAndVerifyTool.class.getClassLoader())) {

                Class<?> guardCls = Class.forName(
                    "io.izzel.arclight.common.mod.mixins.ModMixinCompatibilityGuard", true, guardLoader);
                java.lang.reflect.Method checkCompatMethod = guardCls.getMethod(
                    "checkCompatibility", String.class, ClassNode.class, java.util.function.Function.class);
                java.util.function.Function<String, ClassNode> fullNodeResolver = index::readFullClassNode;

                List<Map<String, Object>> mixins = (List<Map<String, Object>>) manifest.get("mixins");
                int presentModMixinsChecked = 0;
                int compatibleCount = 0;
                int incompatibleCount = 0;
                List<Map<String, Object>> incompatibleDetails = new ArrayList<>();
                List<Map<String, Object>> lambdaChecks = new ArrayList<>();

                for (Map<String, Object> m : mixins) {
                    String mixinClass = String.valueOf(m.get("mixinClass"));
                    String config = String.valueOf(m.get("config"));
                    List<?> platforms = (List<?>) m.get("platforms");
                    if (platforms != null && !platforms.isEmpty() && !platforms.contains("NEOFORGE")) {
                        continue;
                    }
                    String cond = String.valueOf(m.get("loadIfModCondition"));
                    List<?> modIds = (List<?>) m.get("loadIfModIds");
                    boolean railwaysCfg = Boolean.TRUE.equals(m.get("railwaysConfig"));
                    if (railwaysCfg && !installedMods.contains("create")) {
                        continue;
                    }
                    boolean applies = true;
                    if ("PRESENT".equals(cond) && modIds != null && !modIds.isEmpty()) {
                        applies = false;
                        for (Object id : modIds) {
                            if (installedMods.contains(String.valueOf(id))) {
                                applies = true;
                                break;
                            }
                        }
                    } else if ("ABSENT".equals(cond) && modIds != null && !modIds.isEmpty()) {
                        for (Object id : modIds) {
                            if (installedMods.contains(String.valueOf(id))) {
                                applies = false;
                                break;
                            }
                        }
                    }
                    if (!applies) {
                        continue;
                    }

                    List<?> targets = (List<?>) m.get("targets");
                    if ("PRESENT".equals(cond) && targets != null) {
                        ClassNode mixinNode = readMixinClassNode(commonJar, mixinClass);
                        for (Object tObj : targets) {
                            String target = String.valueOf(tObj);
                            presentModMixinsChecked++;
                            String reason = (String) checkCompatMethod.invoke(null, target, mixinNode, fullNodeResolver);
                            if (reason == null) {
                                compatibleCount++;
                            } else {
                                incompatibleCount++;
                                Map<String, Object> item = new LinkedHashMap<>();
                                item.put("config", config);
                                item.put("mixinClass", mixinClass);
                                item.put("targetClass", target);
                                item.put("modIds", modIds);
                                item.put("reason", reason);
                                incompatibleDetails.add(item);
                            }
                        }
                    }

                    if (Boolean.TRUE.equals(m.get("hasLambdaTarget")) && targets != null) {
                        List<?> lambdas = (List<?>) m.get("lambdaTargets");
                        for (Object tObj : targets) {
                            String target = String.valueOf(tObj);
                            ClassNode targetNode = index.readFullClassNode(target);
                            for (Object lObj : lambdas) {
                                String lamRaw = String.valueOf(lObj);
                                String lamName = lamRaw.contains("(")
                                    ? lamRaw.substring(0, lamRaw.indexOf('(')) : lamRaw;
                                String lamDesc = lamRaw.contains("(")
                                    ? lamRaw.substring(lamRaw.indexOf('(')) : null;
                                String status;
                                if (targetNode == null) {
                                    status = "TARGET_MISSING";
                                } else {
                                    boolean found = false;
                                    if (targetNode.methods != null) {
                                        for (MethodNode mn : targetNode.methods) {
                                            if (mn.name.equals(lamName) && (lamDesc == null || mn.desc.equals(lamDesc))) {
                                                found = true;
                                                break;
                                            }
                                        }
                                    }
                                    status = found ? "MATCHED" : "LAMBDA_DRIFT";
                                }
                                Map<String, Object> lr = new LinkedHashMap<>();
                                lr.put("config", config);
                                lr.put("mixinClass", mixinClass);
                                lr.put("targetClass", target);
                                lr.put("lambda", lamRaw);
                                lr.put("status", status);
                                lambdaChecks.add(lr);
                            }
                        }
                    }
                }

                long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
                long lambdaDrifts = lambdaChecks.stream()
                    .filter(x -> !"MATCHED".equals(x.get("status"))).count();

                Map<String, Object> report = new LinkedHashMap<>();
                report.put("elapsedMs", elapsedMs);
                report.put("installedModIds", new ArrayList<>(installedMods));
                report.put("presentModMixinsChecked", presentModMixinsChecked);
                report.put("compatibleCount", compatibleCount);
                report.put("incompatibleCount", incompatibleCount);
                report.put("incompatibleDetails", incompatibleDetails);
                report.put("lambdaTotalChecked", lambdaChecks.size());
                report.put("lambdaDriftCount", lambdaDrifts);
                report.put("lambdaChecks", lambdaChecks);

                Files.createDirectories(outJson.toAbsolutePath().getParent());
                Files.writeString(outJson, MiniJson.stringify(report), StandardCharsets.UTF_8);
                System.out.println("PREFLIGHT_OK elapsedMs=" + elapsedMs
                    + " mods=" + installedMods.size()
                    + " checked=" + presentModMixinsChecked
                    + " compat=" + compatibleCount
                    + " incompat=" + incompatibleCount
                    + " lambdas=" + lambdaChecks.size()
                    + " lambdaDrift=" + lambdaDrifts);
            } finally {
                index.close();
            }
        } finally {
            Files.deleteIfExists(commonJarPath);
        }
    }

    private static ClassNode readMixinClassNode(JarFile commonJar, String mixinClass) throws IOException {
        JarEntry je = commonJar.getJarEntry(mixinClass.replace('.', '/') + ".class");
        if (je == null) {
            return null;
        }
        ClassNode cn = new ClassNode();
        new ClassReader(readAllBytes(commonJar.getInputStream(je))).accept(cn, 0);
        return cn;
    }

    private static Set<String> scanInstalledModIds(Path modsDir) {
        Set<String> modIds = new LinkedHashSet<>();
        if (modsDir == null || !Files.isDirectory(modsDir)) {
            return modIds;
        }
        java.util.regex.Pattern pat = java.util.regex.Pattern.compile("(?m)^\\s*modId\\s*=\\s*\"([^\"]+)\"");
        try (Stream<Path> walk = Files.list(modsDir)) {
            walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".jar")).forEach(p -> {
                try (JarFile jf = new JarFile(p.toFile())) {
                    for (String tomlName : List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
                        JarEntry je = jf.getJarEntry(tomlName);
                        if (je != null) {
                            String txt = readUtf8(jf.getInputStream(je));
                            // Only take modId entries inside [[mods]] sections, before [[dependencies.*]].
                            String[] parts = txt.split("\\[\\[dependencies");
                            java.util.regex.Matcher m = pat.matcher(parts[0]);
                            while (m.find()) {
                                modIds.add(m.group(1));
                            }
                            break;
                        }
                    }
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
        return modIds;
    }

    private static boolean hasAnnotation(List<AnnotationNode> list, String desc) {
        if (list == null) return false;
        for (AnnotationNode ann : list) {
            if (desc.equals(ann.desc)) return true;
        }
        return false;
    }

    private static Map<String, Path> indexExportedClasses(Path mixinOutDir) throws IOException {
        Map<String, Path> map = new HashMap<>();
        if (mixinOutDir == null || !Files.isDirectory(mixinOutDir)) {
            return map;
        }
        try (Stream<Path> walk = Files.walk(mixinOutDir)) {
            walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".class")).forEach(p -> {
                Path rel = mixinOutDir.relativize(p);
                String norm = rel.toString().replace('\\', '/');
                if (norm.startsWith("class/")) {
                    norm = norm.substring("class/".length());
                } else if (norm.startsWith("classes/")) {
                    norm = norm.substring("classes/".length());
                }
                if (norm.endsWith(".class")) {
                    norm = norm.substring(0, norm.length() - 6);
                }
                map.put(norm, p);
            });
        }
        return map;
    }

    private record ClassMeta(String internalName, String superName, List<String> interfaces, boolean isInterface) {
    }

    private static final class BytecodeHierarchyIndex {
        private final Map<String, Path> exportedFiles;
        private final List<JarFile> jars = new ArrayList<>();
        private final List<Path> tempExtractedJars = new ArrayList<>();
        private final Map<String, ClassMeta> cache = new HashMap<>(4096);
        private final ClassMeta missing = new ClassMeta("", null, List.of(), false);

        BytecodeHierarchyIndex(Map<String, Path> exportedFiles, Path commonJar, Path prtsJar,
                               Path librariesDir, Path modsDir) throws IOException {
            this.exportedFiles = exportedFiles;
            addJar(commonJar);
            addJar(prtsJar);
            if (librariesDir != null && Files.isDirectory(librariesDir)) {
                List<Path> libJars = new ArrayList<>();
                try (Stream<Path> walk = Files.walk(librariesDir)) {
                    walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".jar"))
                        .forEach(libJars::add);
                }
                // Put NeoForge-patched MC server jar and NeoForge universal first for true runtime hierarchy.
                libJars.sort(Comparator.comparingInt(p -> {
                    String s = p.getFileName().toString();
                    if (s.startsWith("neoforge-") && s.endsWith("-server.jar")) return 0;
                    if (s.startsWith("neoforge-") && s.contains("universal")) return 1;
                    if (s.startsWith("server-1.21.1") && s.contains("srg")) return 2;
                    if (s.startsWith("server-1.21.1")) return 3;
                    return 4;
                }));
                for (Path j : libJars) {
                    addJar(j);
                }
            }
            if (modsDir != null && Files.isDirectory(modsDir)) {
                try (Stream<Path> walk = Files.list(modsDir)) {
                    walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".jar"))
                        .forEach(this::addModJarWithNestedSafe);
                }
            }
        }

        private void addModJarWithNestedSafe(Path p) {
            try {
                JarFile jf = new JarFile(p.toFile());
                jars.add(jf);
                Enumeration<JarEntry> entries = jf.entries();
                while (entries.hasMoreElements()) {
                    JarEntry je = entries.nextElement();
                    String name = je.getName();
                    if ((name.startsWith("META-INF/jarjar/") || name.startsWith("META-INF/jars/"))
                            && name.endsWith(".jar") && !je.isDirectory()) {
                        Path tmp = Files.createTempFile("prts-jij-", ".jar");
                        tmp.toFile().deleteOnExit();
                        try (InputStream in = jf.getInputStream(je)) {
                            Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                        tempExtractedJars.add(tmp);
                        jars.add(new JarFile(tmp.toFile()));
                    }
                }
            } catch (IOException ignored) {
            }
        }

        void close() {
            for (JarFile jf : jars) {
                try { jf.close(); } catch (IOException ignored) {}
            }
            for (Path tmp : tempExtractedJars) {
                try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            }
        }

        private void addJar(Path p) throws IOException {
            if (p != null && Files.isRegularFile(p)) {
                jars.add(new JarFile(p.toFile()));
            }
        }

        private void addJarSafe(Path p) {
            try {
                addJar(p);
            } catch (IOException ignored) {
            }
        }

        private final Map<String, ClassNode> fullNodeCache = new HashMap<>(512);
        private final ClassNode missingNode = new ClassNode();

        ClassNode readFullClassNode(String dottedClassName) {
            if (dottedClassName == null || dottedClassName.isEmpty()) {
                return null;
            }
            String internal = dottedClassName.replace('.', '/');
            ClassNode cached = fullNodeCache.get(internal);
            if (cached != null) {
                return cached == missingNode ? null : cached;
            }
            byte[] bytes = readClassBytes(internal);
            if (bytes == null) {
                fullNodeCache.put(internal, missingNode);
                return null;
            }
            ClassNode cn = new ClassNode();
            new ClassReader(bytes).accept(cn, 0);
            fullNodeCache.put(internal, cn);
            return cn;
        }

        ClassMeta lookup(String internalName) {
            ClassMeta cached = cache.get(internalName);
            if (cached != null) {
                return cached == missing ? null : cached;
            }
            byte[] bytes = readClassBytes(internalName);
            if (bytes == null) {
                cache.put(internalName, missing);
                return null;
            }
            ClassReader cr = new ClassReader(bytes);
            ClassMeta meta = new ClassMeta(
                cr.getClassName(),
                cr.getSuperName(),
                Arrays.asList(cr.getInterfaces()),
                (cr.getAccess() & Opcodes.ACC_INTERFACE) != 0);
            cache.put(internalName, meta);
            return meta;
        }

        private byte[] readClassBytes(String internalName) {
            Path exported = exportedFiles.get(internalName);
            if (exported != null && Files.isRegularFile(exported)) {
                try {
                    return Files.readAllBytes(exported);
                } catch (IOException ignored) {
                }
            }
            String entry = internalName + ".class";
            for (int i = 0, n = jars.size(); i < n; i++) {
                JarFile jf = jars.get(i);
                JarEntry je = jf.getJarEntry(entry);
                if (je != null) {
                    try (InputStream in = jf.getInputStream(je)) {
                        return readAllBytes(in);
                    } catch (IOException ignored) {
                    }
                }
            }
            try (InputStream in = ClassLoader.getPlatformClassLoader().getResourceAsStream(entry)) {
                if (in != null) {
                    return readAllBytes(in);
                }
            } catch (IOException ignored) {
            }
            return null;
        }
    }

    private static final class PureBytecodeSimpleVerifier extends SimpleVerifier {
        private static final Type OBJECT_TYPE = Type.getObjectType("java/lang/Object");
        private final BytecodeHierarchyIndex index;
        private final Set<String> unknownTypes = new LinkedHashSet<>();

        PureBytecodeSimpleVerifier(BytecodeHierarchyIndex index) {
            super(Opcodes.ASM9, null, null, null, false);
            this.index = index;
        }

        void resetUnknownTypes() {
            unknownTypes.clear();
        }

        Set<String> unknownTypes() {
            return unknownTypes;
        }

        @Override
        protected Class<?> getClass(Type type) {
            throw new UnsupportedOperationException("Class.forName is forbidden in pure-bytecode verifier");
        }

        @Override
        protected boolean isSubTypeOf(BasicValue value, BasicValue expected) {
            Type expectedType = expected.getType();
            Type type = value.getType();
            switch (expectedType.getSort()) {
                case Type.INT:
                case Type.FLOAT:
                case Type.LONG:
                case Type.DOUBLE:
                    return type.equals(expectedType);
                case Type.ARRAY:
                case Type.OBJECT:
                    if (type.equals(NULL_TYPE)) {
                        return true;
                    } else if (type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY) {
                        if (isAssignableFrom(expectedType, type)) {
                            return true;
                        } else if (isInterface(expectedType)) {
                            // JVM verifier allows any reference type to flow into an interface slot
                            // (runtime checkcast/invokeinterface enforces the actual interface contract).
                            return true;
                        } else {
                            return false;
                        }
                    } else {
                        return false;
                    }
                default:
                    throw new AssertionError();
            }
        }

        @Override
        protected boolean isInterface(Type type) {
            if (type.getSort() != Type.OBJECT) {
                return false;
            }
            ClassMeta meta = index.lookup(type.getInternalName());
            if (meta == null) {
                unknownTypes.add(type.getInternalName());
                return false;
            }
            return meta.isInterface();
        }

        @Override
        protected Type getSuperClass(Type type) {
            if (type.getSort() == Type.ARRAY) {
                return OBJECT_TYPE;
            }
            if (type.getSort() != Type.OBJECT) {
                return null;
            }
            ClassMeta meta = index.lookup(type.getInternalName());
            if (meta == null) {
                unknownTypes.add(type.getInternalName());
                return OBJECT_TYPE;
            }
            return meta.superName() == null ? null : Type.getObjectType(meta.superName());
        }

        @Override
        protected boolean isAssignableFrom(Type target, Type source) {
            if (target.equals(source) || OBJECT_TYPE.equals(target)) {
                return true;
            }
            if (source.getSort() == Type.ARRAY) {
                if (target.getSort() == Type.OBJECT) {
                    String tn = target.getInternalName();
                    return "java/lang/Object".equals(tn)
                        || "java/lang/Cloneable".equals(tn)
                        || "java/io/Serializable".equals(tn);
                }
                if (target.getSort() == Type.ARRAY) {
                    if (target.getDimensions() == source.getDimensions()) {
                        Type te = target.getElementType();
                        Type se = source.getElementType();
                        if (te.getSort() == Type.OBJECT && se.getSort() == Type.OBJECT) {
                            return isAssignableFrom(te, se);
                        }
                        return te.equals(se);
                    }
                    if (source.getDimensions() > target.getDimensions()) {
                        Type te = target.getElementType();
                        if (te.getSort() == Type.OBJECT) {
                            String tn = te.getInternalName();
                            return "java/lang/Object".equals(tn)
                                || "java/lang/Cloneable".equals(tn)
                                || "java/io/Serializable".equals(tn);
                        }
                    }
                }
                return false;
            }
            if (target.getSort() != Type.OBJECT || source.getSort() != Type.OBJECT) {
                return false;
            }
            String targetName = target.getInternalName();
            String sourceName = source.getInternalName();
            ClassMeta srcMeta = index.lookup(sourceName);
            if (srcMeta == null) {
                unknownTypes.add(sourceName);
                return false;
            }
            Set<String> visited = new HashSet<>();
            Deque<String> queue = new ArrayDeque<>();
            queue.add(sourceName);
            visited.add(sourceName);
            while (!queue.isEmpty()) {
                String cur = queue.poll();
                if (targetName.equals(cur)) {
                    return true;
                }
                ClassMeta m = index.lookup(cur);
                if (m == null) {
                    unknownTypes.add(cur);
                    continue;
                }
                if (m.superName() != null && visited.add(m.superName())) {
                    queue.add(m.superName());
                }
                for (String iface : m.interfaces()) {
                    if (visited.add(iface)) {
                        queue.add(iface);
                    }
                }
            }
            return false;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (in) {
            return new String(readAllBytes(in), StandardCharsets.UTF_8);
        }
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** Minimal zero-dependency JSON parser and serializer for offline verification tooling. */
    static final class MiniJson {
        private final String s;
        private int pos;

        private MiniJson(String s) {
            this.s = s;
        }

        static Object parse(String json) {
            MiniJson p = new MiniJson(json);
            Object v = p.readValue();
            return v;
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    pos++;
                } else if (c == '/' && pos + 1 < s.length() && s.charAt(pos + 1) == '/') {
                    pos += 2;
                    while (pos < s.length() && s.charAt(pos) != '\n') pos++;
                } else if (c == '/' && pos + 1 < s.length() && s.charAt(pos + 1) == '*') {
                    pos += 2;
                    while (pos + 1 < s.length() && !(s.charAt(pos) == '*' && s.charAt(pos + 1) == '/')) pos++;
                    pos += 2;
                } else {
                    break;
                }
            }
        }

        private Object readValue() {
            skipWs();
            char c = s.charAt(pos);
            return switch (c) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't' -> { pos += 4; yield Boolean.TRUE; }
                case 'f' -> { pos += 5; yield Boolean.FALSE; }
                case 'n' -> { pos += 4; yield null; }
                default -> readNumber();
            };
        }

        private Map<String, Object> readObject() {
            Map<String, Object> m = new LinkedHashMap<>();
            pos++;
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') {
                pos++;
                return m;
            }
            while (pos < s.length()) {
                skipWs();
                if (s.charAt(pos) == '}') {
                    pos++;
                    break;
                }
                String k = readString();
                skipWs();
                pos++; // ':'
                Object v = readValue();
                m.put(k, v);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') {
                    pos++;
                } else if (pos < s.length() && s.charAt(pos) == '}') {
                    pos++;
                    break;
                }
            }
            return m;
        }

        private List<Object> readArray() {
            List<Object> list = new ArrayList<>();
            pos++;
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < s.length()) {
                skipWs();
                if (s.charAt(pos) == ']') {
                    pos++;
                    break;
                }
                list.add(readValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') {
                    pos++;
                } else if (pos < s.length() && s.charAt(pos) == ']') {
                    pos++;
                    break;
                }
            }
            return list;
        }

        private String readString() {
            StringBuilder sb = new StringBuilder();
            pos++; // '"'
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') break;
                if (c == '\\') {
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"', '\\', '/' -> sb.append(e);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            String hex = s.substring(pos, pos + 4);
                            pos += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                        }
                        default -> sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Number readNumber() {
            int start = pos;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            String num = s.substring(start, pos);
            return num.contains(".") || num.contains("e") || num.contains("E")
                ? Double.parseDouble(num) : Long.parseLong(num);
        }

        static String stringify(Object obj) {
            StringBuilder sb = new StringBuilder();
            write(obj, sb, 0);
            sb.append('\n');
            return sb.toString();
        }

        private static void write(Object obj, StringBuilder sb, int indent) {
            if (obj == null) {
                sb.append("null");
            } else if (obj instanceof Boolean || obj instanceof Number) {
                sb.append(obj);
            } else if (obj instanceof String str) {
                sb.append('"');
                for (int i = 0; i < str.length(); i++) {
                    char c = str.charAt(i);
                    switch (c) {
                        case '"' -> sb.append("\\\"");
                        case '\\' -> sb.append("\\\\");
                        case '\b' -> sb.append("\\b");
                        case '\f' -> sb.append("\\f");
                        case '\n' -> sb.append("\\n");
                        case '\r' -> sb.append("\\r");
                        case '\t' -> sb.append("\\t");
                        default -> {
                            if (c < 0x20) {
                                sb.append(String.format("\\u%04x", (int) c));
                            } else {
                                sb.append(c);
                            }
                        }
                    }
                }
                sb.append('"');
            } else if (obj instanceof Map<?, ?> map) {
                sb.append('{');
                if (!map.isEmpty()) {
                    sb.append('\n');
                    int idx = 0;
                    for (Map.Entry<?, ?> e : map.entrySet()) {
                        if (idx++ > 0) sb.append(",\n");
                        indent(sb, indent + 2);
                        write(String.valueOf(e.getKey()), sb, indent + 2);
                        sb.append(": ");
                        write(e.getValue(), sb, indent + 2);
                    }
                    sb.append('\n');
                    indent(sb, indent);
                }
                sb.append('}');
            } else if (obj instanceof List<?> list) {
                sb.append('[');
                if (!list.isEmpty()) {
                    boolean simple = list.stream().allMatch(x -> x == null || x instanceof String || x instanceof Number || x instanceof Boolean);
                    if (simple && list.size() <= 6) {
                        for (int i = 0; i < list.size(); i++) {
                            if (i > 0) sb.append(", ");
                            write(list.get(i), sb, indent);
                        }
                    } else {
                        sb.append('\n');
                        for (int i = 0; i < list.size(); i++) {
                            if (i > 0) sb.append(",\n");
                            indent(sb, indent + 2);
                            write(list.get(i), sb, indent + 2);
                        }
                        sb.append('\n');
                        indent(sb, indent);
                    }
                }
                sb.append(']');
            } else {
                write(String.valueOf(obj), sb, indent);
            }
        }

        private static void indent(StringBuilder sb, int n) {
            for (int i = 0; i < n; i++) sb.append(' ');
        }
    }
}
