/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.prts.audit;

import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Out-of-tree Bukkit audit harness for dynamic Mixin verification.
 * Forces loading and JVM link verification of every MUST_LOAD Mixin target under the real
 * TransformingClassLoader without triggering static initializers ({@code <clinit>}), resets
 * {@code MixinProcessor.errorState} after logging any fault so subsequent targets remain audited,
 * cross-checks {@code PrtsSeams} and {@code ModMixinCompatibilityGuard}, writes {@code runtime-audit.json},
 * and shuts the server down cleanly.
 */
public final class PrtsMixinAuditPlugin extends JavaPlugin implements Listener {

    private final AtomicBoolean executed = new AtomicBoolean();

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        // Fallback if ServerLoadEvent already fired before plugin registration.
        Bukkit.getScheduler().runTaskLater(this, this::runAuditOnce, 20L);
    }

    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        Bukkit.getScheduler().runTask(this, this::runAuditOnce);
    }

    @SuppressWarnings("unchecked")
    private void runAuditOnce() {
        if (!executed.compareAndSet(false, true)) {
            return;
        }
        String manifestPath = System.getProperty("prts.audit.manifest", "targets-manifest.json");
        String outputPath = System.getProperty("prts.audit.output", "runtime-audit.json");
        try {
            ClassLoader mcLoader = resolveServerClassLoader();
            Map<String, Object> manifest = (Map<String, Object>) MiniJson.parse(
                Files.readString(Path.of(manifestPath), StandardCharsets.UTF_8));
            List<Map<String, Object>> mixins = (List<Map<String, Object>>) manifest.get("mixins");

            // 1. Classify all 1,282 mixins first (R-3).
            Map<String, Boolean> modLoadedCache = new LinkedHashMap<>();
            Map<String, List<String>> mustLoadTargets = new LinkedHashMap<>();
            Map<String, String> mixinClassifications = new LinkedHashMap<>();
            List<String> prtsPluginMustApply = new ArrayList<>();
            int platformSkipped = 0;
            int modAbsentSkipped = 0;
            int clientSectionSkipped = 0;
            int mustApplyMixins = 0;

            for (Map<String, Object> m : mixins) {
                String mixinClass = String.valueOf(m.get("mixinClass"));
                String section = String.valueOf(m.get("section"));
                boolean prtsPlugin = Boolean.TRUE.equals(m.get("prtsPlugin"));
                boolean railwaysCfg = Boolean.TRUE.equals(m.get("railwaysConfig"));
                List<?> platforms = (List<?>) m.get("platforms");
                String loadIfCond = String.valueOf(m.get("loadIfModCondition"));
                List<?> loadIfMods = (List<?>) m.get("loadIfModIds");
                List<?> targets = (List<?>) m.get("targets");

                if ("client".equals(section)) {
                    clientSectionSkipped++;
                    mixinClassifications.put(mixinClass, "CLIENT_ONLY_SKIP");
                    continue;
                }
                if (platforms != null && !platforms.isEmpty() && !platforms.contains("NEOFORGE")) {
                    platformSkipped++;
                    mixinClassifications.put(mixinClass, "PLATFORM_SKIP");
                    continue;
                }
                if (railwaysCfg && !isModLoaded(mcLoader, modLoadedCache, "create")) {
                    modAbsentSkipped++;
                    mixinClassifications.put(mixinClass, "MOD_ABSENT_SKIP");
                    continue;
                }
                if (!loadIfCond.isEmpty() && loadIfMods != null && !loadIfMods.isEmpty()) {
                    boolean matches = matchesLoadIfMod(mcLoader, modLoadedCache, loadIfCond, loadIfMods);
                    if (!matches) {
                        modAbsentSkipped++;
                        mixinClassifications.put(mixinClass, "MOD_ABSENT_SKIP");
                        continue;
                    }
                }
                mustApplyMixins++;
                mixinClassifications.put(mixinClass, "MUST_APPLY");
                if (prtsPlugin) {
                    prtsPluginMustApply.add(mixinClass);
                }
                if (targets != null) {
                    for (Object tObj : targets) {
                        String targetClass = String.valueOf(tObj);
                        mustLoadTargets.computeIfAbsent(targetClass, ignored -> new ArrayList<>())
                            .add(mixinClass);
                    }
                }
            }

            // 2. Force-load and link every deduplicated MUST_LOAD target class (R-1 & R-3).
            int loadOk = 0;
            int clientDescSkipped = 0;
            int optDepDescSkipped = 0;
            int hardFailCount = 0;
            int errorStateTrippedCount = 0;
            List<Map<String, Object>> targetResults = new ArrayList<>();
            List<Map<String, Object>> hardFailures = new ArrayList<>();
            List<Map<String, Object>> descSkipDetails = new ArrayList<>();

            for (Map.Entry<String, List<String>> entry : mustLoadTargets.entrySet()) {
                String targetClass = entry.getKey();
                List<String> targetMixins = entry.getValue();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("targetClass", targetClass);
                row.put("mixins", targetMixins);

                Class<?> loaded = null;
                try {
                    loaded = Class.forName(targetClass, false, mcLoader);
                } catch (Throwable t) {
                    boolean tripped = checkAndResetMixinErrorState(mcLoader);
                    if (tripped) {
                        errorStateTrippedCount++;
                    }
                    Map<String, String> curGuard = readGuardSkippedMixins(mcLoader);
                    boolean allGuardSkipped = t instanceof ClassNotFoundException && !targetMixins.isEmpty();
                    if (allGuardSkipped) {
                        for (String mName : targetMixins) {
                            if (!curGuard.containsKey(mName)) {
                                allGuardSkipped = false;
                                break;
                            }
                        }
                    }
                    if (allGuardSkipped) {
                        row.put("status", "GUARD_SKIPPED_ABSENT_TARGET");
                        row.put("phase", "CLASS_FOR_NAME");
                        row.put("exception", t.getClass().getName());
                        row.put("message", safeMessage(t));
                        targetResults.add(row);
                        continue;
                    }
                    hardFailCount++;
                    row.put("status", "HARD_FAIL");
                    row.put("phase", "CLASS_FOR_NAME");
                    row.put("exception", t.getClass().getName());
                    row.put("message", safeMessage(t));
                    row.put("errorStateTripped", tripped);
                    targetResults.add(row);
                    hardFailures.add(row);
                    continue;
                }

                // Step 2: link class and resolve declared member descriptors without running <clinit>.
                try {
                    loaded.getDeclaredMethods();
                    loaded.getDeclaredFields();
                    loaded.getDeclaredConstructors();
                    loadOk++;
                    row.put("status", "OK");
                    targetResults.add(row);
                } catch (Throwable t) {
                    if (isPureClientDescriptorMissing(t)) {
                        clientDescSkipped++;
                        row.put("status", "WEAVE_OK_CLIENT_DESC_SKIP");
                        row.put("phase", "LINK_MEMBERS");
                        row.put("exception", t.getClass().getName());
                        row.put("message", safeMessage(t));
                        targetResults.add(row);
                        descSkipDetails.add(row);
                    } else if (isOptionalSoftDepDescriptorMissing(targetClass, t)) {
                        optDepDescSkipped++;
                        row.put("status", "WEAVE_OK_OPTIONAL_DEP_DESC_SKIP");
                        row.put("phase", "LINK_MEMBERS");
                        row.put("exception", t.getClass().getName());
                        row.put("message", safeMessage(t));
                        targetResults.add(row);
                        descSkipDetails.add(row);
                    } else {
                        hardFailCount++;
                        boolean tripped = checkAndResetMixinErrorState(mcLoader);
                        if (tripped) {
                            errorStateTrippedCount++;
                        }
                        row.put("status", "HARD_FAIL");
                        row.put("phase", "LINK_MEMBERS");
                        row.put("exception", t.getClass().getName());
                        row.put("message", safeMessage(t));
                        row.put("errorStateTripped", tripped);
                        targetResults.add(row);
                        hardFailures.add(row);
                    }
                }
            }

            // Check final MixinProcessor.errorState even if nothing threw into our catch block.
            boolean finalErrorState = checkAndResetMixinErrorState(mcLoader);
            if (finalErrorState) {
                errorStateTrippedCount++;
            }

            // 3. Cross-check ModMixinCompatibilityGuard AFTER all targets have been forced to transform.
            Map<String, String> guardSkipped = readGuardSkippedMixins(mcLoader);

            // 4. Cross-check PrtsSeams: 23 core KERNEL_SEAMS + all 214 PrtsMixinPlugin-managed mixins (R-3).
            Map<String, Object> seamsReport = readPrtsSeamsReport(mcLoader, prtsPluginMustApply, guardSkipped);

            Map<String, Object> report = new LinkedHashMap<>();
            report.put("totalMixinsInManifest", mixins.size());
            report.put("mustApplyMixinCount", mustApplyMixins);
            report.put("platformSkippedMixinCount", platformSkipped);
            report.put("modAbsentSkippedMixinCount", modAbsentSkipped);
            report.put("clientSectionSkippedMixinCount", clientSectionSkipped);
            report.put("mustLoadTargetCount", mustLoadTargets.size());
            report.put("loadOkCount", loadOk);
            report.put("clientDescSkipCount", clientDescSkipped);
            report.put("optDepDescSkipCount", optDepDescSkipped);
            report.put("hardFailCount", hardFailCount);
            report.put("errorStateTrippedCount", errorStateTrippedCount);
            report.put("guardSkippedCount", guardSkipped.size());
            report.put("guardSkippedMixins", guardSkipped);
            report.put("loadedModQueries", modLoadedCache);
            report.put("prtsSeams", seamsReport);
            report.put("hardFailures", hardFailures);
            report.put("descSkipDetails", descSkipDetails);
            report.put("targets", targetResults);

            Path outFile = Path.of(outputPath);
            if (outFile.toAbsolutePath().getParent() != null) {
                Files.createDirectories(outFile.toAbsolutePath().getParent());
            }
            Files.writeString(outFile, MiniJson.stringify(report), StandardCharsets.UTF_8);

            getLogger().info("PRTS_MIXIN_AUDIT_SUMMARY: mixins=" + mixins.size()
                + " mustApply=" + mustApplyMixins
                + " mustLoadTargets=" + mustLoadTargets.size()
                + " loadOk=" + loadOk
                + " clientDescSkip=" + clientDescSkipped
                + " hardFail=" + hardFailCount
                + " errorStateTripped=" + errorStateTrippedCount
                + " guardSkipped=" + guardSkipped.size()
                + " kernelSeamGaps=" + seamsReport.get("kernelSeamGapCount")
                + " prtsPluginUnapplied=" + seamsReport.get("prtsPluginUnappliedCount"));
        } catch (Throwable fatal) {
            getLogger().severe("PRTS_MIXIN_AUDIT_FATAL: " + fatal);
            fatal.printStackTrace();
        } finally {
            Bukkit.getServer().shutdown();
        }
    }

    private static ClassLoader resolveServerClassLoader() {
        try {
            return Class.forName("net.minecraft.server.MinecraftServer").getClassLoader();
        } catch (Throwable ignored) {
            return Bukkit.getServer().getClass().getClassLoader();
        }
    }

    private static boolean matchesLoadIfMod(ClassLoader cl, Map<String, Boolean> cache,
                                            String cond, List<?> modIds) {
        if ("PRESENT".equals(cond)) {
            for (Object id : modIds) {
                if (isModLoaded(cl, cache, String.valueOf(id))) {
                    return true;
                }
            }
            return false;
        }
        if ("ABSENT".equals(cond)) {
            for (Object id : modIds) {
                if (isModLoaded(cl, cache, String.valueOf(id))) {
                    return false;
                }
            }
            return true;
        }
        return true;
    }

    private static boolean isModLoaded(ClassLoader cl, Map<String, Boolean> cache, String modId) {
        Boolean existing = cache.get(modId);
        if (existing != null) {
            return existing;
        }
        boolean loaded = false;
        try {
            Class<?> common = Class.forName("io.izzel.arclight.common.mod.ArclightCommon", false, cl);
            Object api = common.getMethod("api").invoke(null);
            if (api != null) {
                Object res = api.getClass().getMethod("isModLoaded", String.class).invoke(api, modId);
                loaded = Boolean.TRUE.equals(res);
            }
        } catch (Throwable ignored) {
        }
        cache.put(modId, loaded);
        return loaded;
    }

    private static boolean isPureClientDescriptorMissing(Throwable thrown) {
        Throwable cur = thrown;
        int depth = 0;
        while (cur != null && depth++ < 8) {
            String msg = cur.getMessage();
            if (msg != null && (msg.contains("net/minecraft/client/")
                    || msg.contains("net.minecraft.client.")
                    || msg.contains("com/mojang/blaze3d/")
                    || msg.contains("com.mojang.blaze3d."))) {
                if (cur instanceof NoClassDefFoundError
                        || msg.contains("invalid dist DEDICATED_SERVER")) {
                    return true;
                }
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static boolean isOptionalSoftDepDescriptorMissing(String targetClass, Throwable thrown) {
        Throwable cur = thrown;
        int depth = 0;
        while (cur != null && depth++ < 8) {
            if (cur instanceof NoClassDefFoundError) {
                String msg = cur.getMessage();
                if (msg != null && !msg.isEmpty()) {
                    String norm = msg.trim().replace('/', '.');
                    if (norm.startsWith("net.minecraft.") || norm.startsWith("net.neoforged.")
                            || norm.startsWith("org.bukkit.") || norm.startsWith("io.izzel.arclight.")) {
                        return false;
                    }
                    String[] targetParts = targetClass.split("\\.");
                    String ownPrefix = targetParts.length >= 2 ? targetParts[0] + "." + targetParts[1] + "." : targetClass;
                    if (!norm.startsWith(ownPrefix)) {
                        return true;
                    }
                }
            }
            cur = cur.getCause();
        }
        return false;
    }

    private static boolean checkAndResetMixinErrorState(ClassLoader cl) {
        try {
            Class<?> envCls = Class.forName("org.spongepowered.asm.mixin.MixinEnvironment", false, cl);
            Object env = envCls.getMethod("getCurrentEnvironment").invoke(null);
            if (env == null) return false;
            Object transformer = envCls.getMethod("getActiveTransformer").invoke(env);
            if (transformer == null) return false;
            Field procField = findField(transformer.getClass(), "processor");
            if (procField == null) return false;
            procField.setAccessible(true);
            Object processor = procField.get(transformer);
            if (processor == null) return false;
            Field errField = findField(processor.getClass(), "errorState");
            if (errField == null) return false;
            errField.setAccessible(true);
            boolean tripped = errField.getBoolean(processor);
            if (tripped) {
                errField.setBoolean(processor, false);
            }
            return tripped;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> c = cls;
        while (c != null) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> readGuardSkippedMixins(ClassLoader cl) {
        try {
            Class<?> guardCls = Class.forName(
                "io.izzel.arclight.common.mod.mixins.ModMixinCompatibilityGuard", false, cl);
            Object res = guardCls.getMethod("skippedMixins").invoke(null);
            if (res instanceof Map<?, ?> map) {
                Map<String, String> copy = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    copy.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
                return copy;
            }
        } catch (Throwable ignored) {
        }
        return Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readPrtsSeamsReport(
            ClassLoader cl, List<String> prtsPluginMustApply, Map<String, String> guardSkipped) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            Class<?> seamsCls = Class.forName(
                "io.izzel.arclight.common.prts.support.PrtsSeams", false, cl);
            Class<?> switchesCls = Class.forName(
                "io.izzel.arclight.common.prts.PrtsSwitches", false, cl);
            Method enabledMethod = switchesCls.getMethod("enabled", String.class);

            java.util.function.Predicate<String> catEnabled = cat -> {
                try {
                    return Boolean.TRUE.equals(enabledMethod.invoke(null, cat));
                } catch (Throwable ignored) {
                    return true;
                }
            };

            List<?> states = (List<?>) seamsCls.getMethod("states", java.util.function.Predicate.class)
                .invoke(null, catEnabled);
            List<String> kernelGaps = new ArrayList<>();
            List<String> kernelUnapplied = new ArrayList<>();
            for (Object st : states) {
                boolean reachable = Boolean.TRUE.equals(st.getClass().getMethod("reachable").invoke(st));
                boolean applied = Boolean.TRUE.equals(st.getClass().getMethod("applied").invoke(st));
                Object seam = st.getClass().getMethod("seam").invoke(st);
                String seamId = String.valueOf(seam.getClass().getMethod("seamId").invoke(seam));
                if (!reachable) {
                    kernelGaps.add(seamId);
                }
                if (!applied) {
                    kernelUnapplied.add(seamId);
                }
            }

            Field decisionsField = seamsCls.getDeclaredField("DECISIONS");
            Field appliedField = seamsCls.getDeclaredField("APPLIED");
            decisionsField.setAccessible(true);
            appliedField.setAccessible(true);
            Map<String, Boolean> decisions = (Map<String, Boolean>) decisionsField.get(null);
            Map<String, Boolean> applied = (Map<String, Boolean>) appliedField.get(null);

            List<String> unappliedPrts = new ArrayList<>();
            List<String> decidedFalsePrts = new ArrayList<>();
            int appliedPrtsCount = 0;
            for (String m : prtsPluginMustApply) {
                if (guardSkipped.containsKey(m)) {
                    continue;
                }
                Boolean dec = decisions.get(m);
                boolean isApplied = Boolean.TRUE.equals(applied.get(m));
                if (Boolean.FALSE.equals(dec)) {
                    decidedFalsePrts.add(m);
                }
                if (isApplied) {
                    appliedPrtsCount++;
                } else {
                    unappliedPrts.add(m);
                }
            }

            out.put("kernelSeamTotal", states.size());
            out.put("kernelSeamGapCount", kernelGaps.size());
            out.put("kernelSeamGaps", kernelGaps);
            out.put("kernelSeamUnappliedCount", kernelUnapplied.size());
            out.put("kernelSeamUnapplied", kernelUnapplied);
            out.put("prtsPluginMustApplyCount", prtsPluginMustApply.size());
            out.put("prtsPluginAppliedCount", appliedPrtsCount);
            out.put("prtsPluginDecidedFalseCount", decidedFalsePrts.size());
            out.put("prtsPluginDecidedFalse", decidedFalsePrts);
            out.put("prtsPluginUnappliedCount", unappliedPrts.size());
            out.put("prtsPluginUnapplied", unappliedPrts);
        } catch (Throwable t) {
            out.put("error", t.toString());
            out.put("kernelSeamGapCount", -1);
            out.put("prtsPluginUnappliedCount", -1);
        }
        return out;
    }

    private static String safeMessage(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = t;
        int depth = 0;
        while (cur != null && depth++ < 4) {
            if (depth > 1) sb.append(" <- ");
            sb.append(cur.getClass().getSimpleName());
            if (cur.getMessage() != null) {
                sb.append(": ").append(cur.getMessage());
            }
            cur = cur.getCause();
        }
        return sb.toString();
    }

    static final class MiniJson {
        private final String s;
        private int pos;

        private MiniJson(String s) {
            this.s = s;
        }

        static Object parse(String json) {
            return new MiniJson(json).readValue();
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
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
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return m; }
            while (pos < s.length()) {
                skipWs();
                if (s.charAt(pos) == '}') { pos++; break; }
                String k = readString();
                skipWs();
                pos++;
                Object v = readValue();
                m.put(k, v);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') pos++;
                else if (pos < s.length() && s.charAt(pos) == '}') { pos++; break; }
            }
            return m;
        }

        private List<Object> readArray() {
            List<Object> list = new ArrayList<>();
            pos++;
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                skipWs();
                if (s.charAt(pos) == ']') { pos++; break; }
                list.add(readValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') pos++;
                else if (pos < s.length() && s.charAt(pos) == ']') { pos++; break; }
            }
            return list;
        }

        private String readString() {
            StringBuilder sb = new StringBuilder();
            pos++;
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
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') pos++;
                else break;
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
            if (obj == null) sb.append("null");
            else if (obj instanceof Boolean || obj instanceof Number) sb.append(obj);
            else if (obj instanceof String str) {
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
                            if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                            else sb.append(c);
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
