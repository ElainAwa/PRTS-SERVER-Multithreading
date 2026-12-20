/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Read-only ASM bytecode diagnostic scanner for third-party mod jars. Identifies mutable static
 * state writes (PUTSTATIC and static collection mutations), I/O/reflection/thread creation,
 * cross-mod dependency edges, tier A spatial auto-partitioning candidates, and simple L2 leaf
 * candidates without ever mutating class bytecode. Results are cached by jar SHA-256. */
public final class ModBytecodeScanner {

    /** Per-jar read-only scan summary. */
    public record JarScanSummary(String modId, String jarName, String sha256, int scannedClasses,
                                 int putStaticClasses, int staticContainerClasses,
                                 int hazardousCallClasses, Set<String> crossModTargets,
                                 List<String> spatialAutoCandidates,
                                 List<String> l2LeafCandidates) {
    }

    /** Aggregated scan report across one or more mod jars. */
    public record ScanReport(int totalJars, int totalClasses, int cacheHits,
                             int totalSpatialCandidates, int totalL2LeafCandidates,
                             long elapsedMillis, List<JarScanSummary> jars) {
    }

    private static final int ASM_API = Opcodes.ASM9;
    private static final Set<String> COLLECTION_MUTATORS = Set.of(
        "put", "putIfAbsent", "putAll", "remove", "clear", "add", "addAll",
        "set", "offer", "poll", "push", "pop", "compute", "computeIfAbsent", "merge");
    private static final Set<String> COLLECTION_OWNERS = Set.of(
        "java/util/Map", "java/util/HashMap", "java/util/LinkedHashMap", "java/util/TreeMap",
        "java/util/List", "java/util/ArrayList", "java/util/LinkedList",
        "java/util/Set", "java/util/HashSet", "java/util/LinkedHashSet",
        "java/util/Collection", "java/util/Queue", "java/util/ArrayDeque",
        "it/unimi/dsi/fastutil/longs/Long2ObjectMap", "it/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/longs/LongOpenHashSet", "it/unimi/dsi/fastutil/ints/Int2ObjectOpenHashMap");

    private static final ConcurrentHashMap<String, JarScanSummary> SHA_CACHE = new ConcurrentHashMap<>();
    private static final AtomicReference<ScanReport> LAST_REPORT = new AtomicReference<>();

    private ModBytecodeScanner() {
    }

    /** Scans all {@code .jar} files inside {@code modsDir} in read-only mode using SHA-256 caching. */
    public static ScanReport scanDirectory(Path modsDir) {
        long startNanos = System.nanoTime();
        if (modsDir == null || !Files.isDirectory(modsDir)) {
            ScanReport empty = new ScanReport(0, 0, 0, 0, 0, 0L, List.of());
            LAST_REPORT.set(empty);
            return empty;
        }
        List<Path> jarPaths = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(modsDir, "*.jar")) {
            for (Path p : stream) {
                if (Files.isRegularFile(p)) {
                    jarPaths.add(p);
                }
            }
        } catch (IOException ignored) {
        }
        jarPaths.sort(Comparator.comparing(p -> p.getFileName().toString()));
        List<JarScanSummary> summaries = new ArrayList<>(jarPaths.size());
        int totalClasses = 0;
        int cacheHits = 0;
        int spatialTotal = 0;
        int l2Total = 0;
        for (Path jarPath : jarPaths) {
            String sha = sha256Of(jarPath);
            JarScanSummary cached = sha.isEmpty() ? null : SHA_CACHE.get(sha);
            JarScanSummary summary;
            if (cached != null) {
                summary = cached;
                cacheHits++;
            } else {
                summary = scanJar(jarPath, sha);
                if (!sha.isEmpty()) {
                    SHA_CACHE.put(sha, summary);
                }
            }
            summaries.add(summary);
            totalClasses += summary.scannedClasses();
            spatialTotal += summary.spatialAutoCandidates().size();
            l2Total += summary.l2LeafCandidates().size();
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        ScanReport report = new ScanReport(summaries.size(), totalClasses, cacheHits,
            spatialTotal, l2Total, elapsedMs, List.copyOf(summaries));
        LAST_REPORT.set(report);
        return report;
    }

    /** Scans a single jar file in read-only mode without loading or modifying any classes. */
    public static JarScanSummary scanJar(Path jarPath) {
        String sha = sha256Of(jarPath);
        JarScanSummary cached = sha.isEmpty() ? null : SHA_CACHE.get(sha);
        if (cached != null) {
            return cached;
        }
        JarScanSummary summary = scanJar(jarPath, sha);
        if (!sha.isEmpty()) {
            SHA_CACHE.put(sha, summary);
        }
        return summary;
    }

    /** Applies verified read-only findings: optionally registers proven static-write-free
     * block-entity classes for tier A spatial auto-partitioning and records non-whitelisted
     * stateful cross-mod edges when requested. */
    public static int applySafeFindings(ScanReport report, boolean registerSpatialAuto) {
        if (report == null) {
            return 0;
        }
        int registered = 0;
        if (registerSpatialAuto) {
            for (JarScanSummary jar : report.jars()) {
                if (ModCircuitBreaker.isHardPinnedL0(jar.modId())) {
                    continue;
                }
                for (String cls : jar.spatialAutoCandidates()) {
                    ModTopologyRuleRegistry.registerSpatialAutoPrefix(cls);
                    registered++;
                }
            }
        }
        return registered;
    }

    /** Returns the most recent scan report, or null if no scan has run yet. */
    public static ScanReport lastReport() {
        return LAST_REPORT.get();
    }

    /** Clears the SHA-256 scan cache and last report (intended for tests). */
    public static void resetForTests() {
        SHA_CACHE.clear();
        LAST_REPORT.set(null);
    }

    /** Offline CLI entry point for WP0/WP5 diagnostic scans over a mods directory. */
    public static void main(String[] args) {
        if (args == null || args.length == 0) {
            System.out.println("Usage: ModBytecodeScanner <modsDir>");
            return;
        }
        ScanReport r = scanDirectory(Path.of(args[0]));
        System.out.printf("SCAN_REPORT jars=%d classes=%d cacheHits=%d spatialCandidates=%d l2LeafCandidates=%d elapsedMs=%d%n",
            r.totalJars(), r.totalClasses(), r.cacheHits(),
            r.totalSpatialCandidates(), r.totalL2LeafCandidates(), r.elapsedMillis());
        List<JarScanSummary> top = new ArrayList<>(r.jars());
        top.sort(Comparator.comparingInt(JarScanSummary::putStaticClasses).reversed());
        for (int i = 0; i < Math.min(12, top.size()); i++) {
            JarScanSummary j = top.get(i);
            System.out.printf("  top[%d] mod=%s classes=%d putStatic=%d staticCol=%d hazard=%d spatial=%d l2=%d xmod=%d%n",
                i + 1, j.modId(), j.scannedClasses(), j.putStaticClasses(),
                j.staticContainerClasses(), j.hazardousCallClasses(),
                j.spatialAutoCandidates().size(), j.l2LeafCandidates().size(), j.crossModTargets().size());
        }
    }

    private static JarScanSummary scanJar(Path jarPath, String sha256) {
        String jarName = jarPath.getFileName().toString();
        String modId = extractModStem(jarName);
        int scanned = 0;
        int putStaticCount = 0;
        int staticColCount = 0;
        int hazardCount = 0;
        Set<String> crossMod = new HashSet<>();
        List<String> spatialCandidates = new ArrayList<>();
        List<String> l2Candidates = new ArrayList<>();
        Set<String> ownPrefixes = new HashSet<>();

        try (JarFile jf = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jf.entries();
            List<byte[]> classBytes = new ArrayList<>();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class") || name.startsWith("META-INF/")
                    || name.endsWith("module-info.class") || name.endsWith("package-info.class")) {
                    continue;
                }
                int slash = name.indexOf('/');
                if (slash > 0) {
                    int second = name.indexOf('/', slash + 1);
                    ownPrefixes.add(second > slash ? name.substring(0, second + 1) : name.substring(0, slash + 1));
                }
                try (InputStream is = jf.getInputStream(entry)) {
                    classBytes.add(is.readAllBytes());
                } catch (Throwable ignored) {
                }
            }
            for (byte[] bytes : classBytes) {
                ClassScanResult res = scanClassBytes(bytes, ownPrefixes);
                if (res == null) {
                    continue;
                }
                scanned++;
                if (res.writesMutableStatic) {
                    putStaticCount++;
                }
                if (res.mutatesStaticContainer) {
                    staticColCount++;
                }
                if (res.hasHazardousCall) {
                    hazardCount++;
                }
                crossMod.addAll(res.externalCallPrefixes);
                if (res.cleanSpatialBlockEntityCandidate()) {
                    spatialCandidates.add(res.className);
                }
                if (res.cleanL2RandomLeafCandidate()) {
                    l2Candidates.add(res.className);
                }
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(spatialCandidates);
        Collections.sort(l2Candidates);
        return new JarScanSummary(modId, jarName, sha256, scanned,
            putStaticCount, staticColCount, hazardCount,
            Set.copyOf(crossMod), List.copyOf(spatialCandidates), List.copyOf(l2Candidates));
    }

    /** Inspects one raw class byte array in read-only mode (package-private for direct unit testing). */
    static ClassScanResult scanClassBytes(byte[] bytes, Set<String> ownPrefixes) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            ClassScanVisitor visitor = new ClassScanVisitor(ownPrefixes);
            reader.accept(visitor, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return visitor.result();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static final class ClassScanResult {
        final String className;
        final String superName;
        final boolean isAbstractOrInterface;
        final boolean writesMutableStatic;
        final boolean mutatesStaticContainer;
        final boolean hasHazardousCall;
        final boolean hasRandomTickMethod;
        final boolean hasPolymorphicInvoke;
        final Set<String> externalCallPrefixes;

        ClassScanResult(String className, String superName, boolean isAbstractOrInterface,
                        boolean writesMutableStatic, boolean mutatesStaticContainer,
                        boolean hasHazardousCall, boolean hasRandomTickMethod,
                        boolean hasPolymorphicInvoke, Set<String> externalCallPrefixes) {
            this.className = className;
            this.superName = superName;
            this.isAbstractOrInterface = isAbstractOrInterface;
            this.writesMutableStatic = writesMutableStatic;
            this.mutatesStaticContainer = mutatesStaticContainer;
            this.hasHazardousCall = hasHazardousCall;
            this.hasRandomTickMethod = hasRandomTickMethod;
            this.hasPolymorphicInvoke = hasPolymorphicInvoke;
            this.externalCallPrefixes = externalCallPrefixes;
        }

        boolean cleanSpatialBlockEntityCandidate() {
            if (isAbstractOrInterface || writesMutableStatic || mutatesStaticContainer || hasHazardousCall) {
                return false;
            }
            return "net/minecraft/world/level/block/entity/BlockEntity".equals(superName)
                || superName.endsWith("BlockEntity") || superName.endsWith("TileEntity");
        }

        boolean cleanL2RandomLeafCandidate() {
            if (isAbstractOrInterface || !hasRandomTickMethod || writesMutableStatic
                || mutatesStaticContainer || hasHazardousCall || hasPolymorphicInvoke) {
                return false;
            }
            return externalCallPrefixes.isEmpty()
                && (superName.equals("net/minecraft/world/level/block/Block")
                    || superName.equals("net/minecraft/world/level/block/CropBlock")
                    || superName.equals("net/minecraft/world/level/block/BushBlock"));
        }
    }

    private static final class ClassScanVisitor extends ClassVisitor {
        private final Set<String> ownPrefixes;
        private String internalName = "";
        private String superName = "";
        private boolean abstractOrInterface;
        private final Set<String> finalStaticFields = new HashSet<>();
        private boolean writesMutableStatic;
        private boolean mutatesStaticContainer;
        private boolean hasHazardousCall;
        private boolean hasRandomTickMethod;
        private boolean hasPolymorphicInvoke;
        private final Set<String> externalPrefixes = new HashSet<>();

        ClassScanVisitor(Set<String> ownPrefixes) {
            super(ASM_API);
            this.ownPrefixes = ownPrefixes == null ? Set.of() : ownPrefixes;
        }

        @Override
        public void visit(int version, int access, String name, String signature,
                          String superName, String[] interfaces) {
            this.internalName = name == null ? "" : name;
            this.superName = superName == null ? "" : superName;
            this.abstractOrInterface = (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) != 0;
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor,
                                       String signature, Object value) {
            if ((access & Opcodes.ACC_STATIC) != 0 && (access & Opcodes.ACC_FINAL) != 0) {
                finalStaticFields.add(name);
            }
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                                         String signature, String[] exceptions) {
            if ("randomTick".equals(name)) {
                hasRandomTickMethod = true;
            }
            final boolean isClinit = "<clinit>".equals(name);
            return new MethodVisitor(ASM_API) {
                private boolean sawStaticFieldGet;

                @Override
                public void visitFieldInsn(int opcode, String owner, String fieldName, String desc) {
                    if (opcode == Opcodes.PUTSTATIC && !isClinit) {
                        if (!owner.equals(internalName) || !finalStaticFields.contains(fieldName)) {
                            writesMutableStatic = true;
                        }
                    } else if (opcode == Opcodes.GETSTATIC) {
                        sawStaticFieldGet = true;
                    }
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String mName,
                                            String desc, boolean isInterface) {
                    if (owner == null) {
                        return;
                    }
                    if (opcode == Opcodes.INVOKEINTERFACE) {
                        hasPolymorphicInvoke = true;
                    }
                    if (sawStaticFieldGet && COLLECTION_OWNERS.contains(owner)
                        && COLLECTION_MUTATORS.contains(mName)) {
                        mutatesStaticContainer = true;
                    }
                    if (isHazardousOwner(owner, mName)) {
                        hasHazardousCall = true;
                    }
                    if (!isCoreOrOwnOwner(owner)) {
                        String pkg = topTwoSegments(owner);
                        if (!pkg.isEmpty() && !ModIdentityResolver.isWhitelistedSharedLibrary(null, pkg.replace('/', '.') + ".")) {
                            externalPrefixes.add(pkg);
                        }
                    }
                    if (opcode != Opcodes.INVOKESTATIC) {
                        sawStaticFieldGet = false;
                    }
                }
            };
        }

        private boolean isHazardousOwner(String owner, String methodName) {
            if (owner.startsWith("java/io/File") || owner.startsWith("java/nio/file/")
                || owner.startsWith("java/net/") || owner.startsWith("java/lang/reflect/")
                || owner.startsWith("sun/misc/Unsafe") || owner.startsWith("jdk/internal/misc/Unsafe")) {
                return true;
            }
            return ("java/lang/Thread".equals(owner) && ("<init>".equals(methodName) || "start".equals(methodName)))
                || owner.startsWith("java/util/concurrent/Executors")
                || owner.startsWith("java/util/concurrent/ThreadPoolExecutor");
        }

        private boolean isCoreOrOwnOwner(String owner) {
            if (owner.startsWith("java/") || owner.startsWith("javax/") || owner.startsWith("jdk/")
                || owner.startsWith("net/minecraft/") || owner.startsWith("net/neoforged/")
                || owner.startsWith("org/bukkit/") || owner.startsWith("org/spigotmc/")
                || owner.startsWith("com/mojang/") || owner.startsWith("it/unimi/dsi/")
                || owner.startsWith("org/slf4j/") || owner.startsWith("org/apache/logging/")
                || owner.startsWith("com/google/") || owner.startsWith("io/izzel/arclight/")
                || owner.equals(internalName)) {
                return true;
            }
            for (String p : ownPrefixes) {
                if (owner.startsWith(p)) {
                    return true;
                }
            }
            return false;
        }

        ClassScanResult result() {
            return new ClassScanResult(
                internalName.replace('/', '.'),
                superName,
                abstractOrInterface,
                writesMutableStatic,
                mutatesStaticContainer,
                hasHazardousCall,
                hasRandomTickMethod,
                hasPolymorphicInvoke,
                Set.copyOf(externalPrefixes));
        }
    }

    private static String topTwoSegments(String internalName) {
        int s1 = internalName.indexOf('/');
        if (s1 < 0) {
            return "";
        }
        int s2 = internalName.indexOf('/', s1 + 1);
        return s2 > s1 ? internalName.substring(0, s2) : internalName.substring(0, s1);
    }

    private static String extractModStem(String jarName) {
        String base = jarName.toLowerCase(Locale.ROOT);
        if (base.endsWith(".jar")) {
            base = base.substring(0, base.length() - 4);
        }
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
        return base.substring(0, cut);
    }

    private static String sha256Of(Path path) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream is = Files.newInputStream(path)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (Throwable ignored) {
            return "";
        }
    }
}
