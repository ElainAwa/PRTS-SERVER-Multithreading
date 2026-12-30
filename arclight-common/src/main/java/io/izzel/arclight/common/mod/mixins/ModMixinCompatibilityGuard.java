/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mod.mixins;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.MixinService;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Pre-flight bytecode compatibility guard for optional mod-integration mixins.
 * Verifies target classes, shadowed members, injector targets, and INVOKE/FIELD points before
 * Sponge Mixin applies a {@code @LoadIfMod(PRESENT)} mixin, skipping incompatible entries cleanly
 * so different mod versions never crash server startup. */
public final class ModMixinCompatibilityGuard {

    private static final Logger LOGGER = LogManager.getLogger("PRTS-ModCompat");

    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String COERCE_DESC = "Lorg/spongepowered/asm/mixin/injection/Coerce;";
    private static final Set<String> INJECTOR_DESCS = Set.of(
        "Lorg/spongepowered/asm/mixin/injection/Inject;",
        "Lorg/spongepowered/asm/mixin/injection/Redirect;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyArg;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;",
        "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;",
        "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;",
        "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;",
        "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;",
        "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;"
    );

    private static final Map<String, ClassNode> TARGET_CACHE = new ConcurrentHashMap<>();
    private static final ClassNode MISSING_SENTINEL = new ClassNode();
    private static final Map<String, String> SKIPPED_MIXINS = new ConcurrentHashMap<>();

    private ModMixinCompatibilityGuard() {
    }

    /** Returns an unmodifiable map of skipped optional mod mixins to their incompatibility reasons. */
    public static Map<String, String> skippedMixins() {
        return Collections.unmodifiableMap(SKIPPED_MIXINS);
    }

    /** Returns true if an optional mod mixin was skipped during startup pre-flight. */
    public static boolean wasSkipped(String mixinClassName) {
        return mixinClassName != null && SKIPPED_MIXINS.containsKey(mixinClassName);
    }

    /** Validates a {@code @LoadIfMod(PRESENT)} mixin against the installed target class bytecode.
     * Returns {@code true} if compatible, or {@code false} after logging a single concise warning. */
    static boolean isCompatible(String targetClassName, String mixinClassName, ClassNode mixinNode) {
        if (targetClassName == null || targetClassName.isEmpty() || mixinNode == null) {
            return true;
        }
        IMixinService service;
        try {
            service = MixinService.getService();
        } catch (Throwable ignored) {
            return true;
        }
        if (service == null) {
            return true;
        }
        Function<String, ClassNode> resolver = className -> loadClassNodeCached(service, className);
        String reason = checkCompatibility(targetClassName, mixinNode, resolver);
        if (reason != null) {
            SKIPPED_MIXINS.put(mixinClassName, reason);
            LOGGER.warn("[PRTS-modsupport] Skipping incompatible mixin {} -> {} ({}); server will continue with fallback behavior",
                simpleName(mixinClassName), targetClassName, reason);
            return false;
        }
        return true;
    }

    /** Pure bytecode compatibility check exposed for unit testing and offline verification.
     * Returns {@code null} when compatible, or a human-readable incompatibility reason otherwise. */
    public static String checkCompatibility(String targetClassName, ClassNode mixinNode,
                                            Function<String, ClassNode> classResolver) {
        ClassNode targetNode = classResolver.apply(targetClassName);
        if (targetNode == null) {
            return "target class not found in installed mod version";
        }
        HierarchyMembers hierarchy = collectHierarchy(targetNode, classResolver);

        if (mixinNode.fields != null) {
            for (FieldNode field : mixinNode.fields) {
                AnnotationNode shadow = findAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC);
                if (shadow == null) {
                    continue;
                }
                List<String> candidates = shadowCandidates(field.name, shadow);
                if (!matchesAnyField(hierarchy.allFields, candidates, field.desc)) {
                    return "missing @Shadow field " + field.name + ":" + field.desc;
                }
            }
        }

        if (mixinNode.methods != null) {
            for (MethodNode method : mixinNode.methods) {
                AnnotationNode shadow = findAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC);
                if (shadow != null) {
                    List<String> candidates = shadowCandidates(method.name, shadow);
                    boolean loose = hasCoerceOrObject(method);
                    if (!matchesAnyShadowMethod(hierarchy.allMethods, candidates, method.desc, loose)) {
                        return "missing @Shadow method " + method.name + method.desc;
                    }
                    continue;
                }
                AnnotationNode overwrite = findAnnotation(method.visibleAnnotations, method.invisibleAnnotations, OVERWRITE_DESC);
                if (overwrite != null) {
                    if (!hierarchy.declaredMethods.containsKey(method.name)) {
                        return "missing @Overwrite target " + method.name;
                    }
                    continue;
                }
                String injReason = checkInjectors(method, hierarchy.declaredMethodNodes);
                if (injReason != null) {
                    return injReason;
                }
            }
        }
        return null;
    }

    private static String checkInjectors(MethodNode mixinMethod, Map<String, List<MethodNode>> declaredMethodNodes) {
        List<AnnotationNode> allAnns = allAnnotations(mixinMethod.visibleAnnotations, mixinMethod.invisibleAnnotations);
        for (AnnotationNode ann : allAnns) {
            if (!INJECTOR_DESCS.contains(ann.desc)) {
                continue;
            }
            Integer require = getIntValue(ann, "require");
            if (require != null && require.intValue() == 0) {
                continue;
            }
            List<String> methodSpecs = getStringList(ann, "method");
            if (methodSpecs.isEmpty()) {
                continue;
            }
            List<MethodNode> matchedTargets = new ArrayList<>();
            for (String rawSpec : methodSpecs) {
                String spec = stripOwnerPrefix(rawSpec.trim());
                if (spec.isEmpty() || spec.contains("*")) {
                    continue;
                }
                List<MethodNode> hits = matchDeclaredMethods(declaredMethodNodes, spec);
                if (hits.isEmpty()) {
                    // Mixin-injected target methods (e.g. modid$method) are woven at apply time and
                    // do not exist in raw untransformed target bytecode.
                    if (isCrossMixinMethodSpec(spec)) {
                        continue;
                    }
                    return "missing target method " + spec;
                }
                matchedTargets.addAll(hits);
            }
            String atReason = checkAtTargets(ann, matchedTargets);
            if (atReason != null) {
                return atReason;
            }
        }
        return null;
    }

    private static String checkAtTargets(AnnotationNode injectorAnn, List<MethodNode> targetMethods) {
        if (targetMethods.isEmpty()) {
            return null;
        }
        List<AnnotationNode> atNodes = getAnnotationList(injectorAnn, "at");
        for (AnnotationNode at : atNodes) {
            String value = getStringValue(at, "value");
            String target = getStringValue(at, "target");
            if (value == null || target == null || !target.startsWith("L")) {
                continue;
            }
            if ("INVOKE".equals(value)) {
                int semi = target.indexOf(';');
                int paren = target.indexOf('(', semi + 1);
                if (semi <= 1 || paren <= semi + 1) {
                    continue;
                }
                String owner = target.substring(1, semi);
                String name = target.substring(semi + 1, paren);
                String desc = target.substring(paren);
                if (!hasMethodInsn(targetMethods, owner, name, desc)) {
                    return "missing @At(INVOKE) target " + target;
                }
            } else if ("FIELD".equals(value)) {
                int semi = target.indexOf(';');
                int colon = target.indexOf(':', semi + 1);
                if (semi <= 1 || colon <= semi + 1) {
                    continue;
                }
                String owner = target.substring(1, semi);
                String name = target.substring(semi + 1, colon);
                String desc = target.substring(colon + 1);
                if (!hasFieldInsn(targetMethods, owner, name, desc)) {
                    return "missing @At(FIELD) target " + target;
                }
            }
        }
        return null;
    }

    private static boolean hasMethodInsn(List<MethodNode> methods, String owner, String name, String desc) {
        for (MethodNode m : methods) {
            if (m.instructions == null) {
                continue;
            }
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode mi
                    && mi.owner.equals(owner) && mi.name.equals(name) && mi.desc.equals(desc)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasFieldInsn(List<MethodNode> methods, String owner, String name, String desc) {
        for (MethodNode m : methods) {
            if (m.instructions == null) {
                continue;
            }
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof FieldInsnNode fi
                    && fi.owner.equals(owner) && fi.name.equals(name) && fi.desc.equals(desc)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<MethodNode> matchDeclaredMethods(Map<String, List<MethodNode>> declared, String spec) {
        int paren = spec.indexOf('(');
        if (paren > 0) {
            String name = spec.substring(0, paren);
            String desc = spec.substring(paren);
            List<MethodNode> overloads = declared.get(name);
            if (overloads == null) {
                return List.of();
            }
            List<MethodNode> hits = new ArrayList<>(1);
            for (MethodNode m : overloads) {
                if (m.desc.equals(desc)) {
                    hits.add(m);
                }
            }
            return hits;
        }
        List<MethodNode> overloads = declared.get(spec);
        return overloads != null ? overloads : List.of();
    }

    private static HierarchyMembers collectHierarchy(ClassNode targetNode, Function<String, ClassNode> resolver) {
        Map<String, Set<String>> allFields = new HashMap<>();
        Map<String, Set<String>> allMethods = new HashMap<>();
        Map<String, Set<String>> declaredMethods = new HashMap<>();
        Map<String, List<MethodNode>> declaredMethodNodes = new HashMap<>();

        if (targetNode.methods != null) {
            for (MethodNode m : targetNode.methods) {
                declaredMethods.computeIfAbsent(m.name, k -> new HashSet<>()).add(m.desc);
                declaredMethodNodes.computeIfAbsent(m.name, k -> new ArrayList<>(2)).add(m);
            }
        }

        Set<String> visited = new HashSet<>();
        List<ClassNode> queue = new ArrayList<>();
        queue.add(targetNode);
        if (targetNode.name != null) {
            visited.add(targetNode.name);
        }
        for (int i = 0; i < queue.size(); i++) {
            ClassNode cur = queue.get(i);
            if (cur.fields != null) {
                for (FieldNode f : cur.fields) {
                    allFields.computeIfAbsent(f.name, k -> new HashSet<>()).add(f.desc);
                }
            }
            if (cur.methods != null) {
                for (MethodNode m : cur.methods) {
                    allMethods.computeIfAbsent(m.name, k -> new HashSet<>()).add(m.desc);
                }
            }
            if (cur.superName != null && !"java/lang/Object".equals(cur.superName) && visited.add(cur.superName)) {
                ClassNode sup = resolver.apply(cur.superName.replace('/', '.'));
                if (sup != null) {
                    queue.add(sup);
                }
            }
            if (cur.interfaces != null) {
                for (String iface : cur.interfaces) {
                    if (visited.add(iface)) {
                        ClassNode in = resolver.apply(iface.replace('/', '.'));
                        if (in != null) {
                            queue.add(in);
                        }
                    }
                }
            }
        }
        return new HierarchyMembers(allFields, allMethods, declaredMethods, declaredMethodNodes);
    }

    private static ClassNode loadClassNodeCached(IMixinService service, String className) {
        String dotName = className.replace('/', '.');
        ClassNode cached = TARGET_CACHE.get(dotName);
        if (cached != null) {
            return cached == MISSING_SENTINEL ? null : cached;
        }
        String resource = dotName.replace('.', '/') + ".class";
        ClassNode loaded = readFromStream(service.getResourceAsStream(resource));
        if (loaded == null) {
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            if (tccl != null) {
                loaded = readFromStream(tccl.getResourceAsStream(resource));
            }
        }
        if (loaded == null) {
            try {
                IClassBytecodeProvider provider = service.getBytecodeProvider();
                if (provider != null) {
                    loaded = provider.getClassNode(dotName, true);
                }
            } catch (Throwable ignored) {
                loaded = null;
            }
        }
        TARGET_CACHE.put(dotName, loaded != null ? loaded : MISSING_SENTINEL);
        return loaded;
    }

    private static ClassNode readFromStream(InputStream in) {
        if (in == null) {
            return null;
        }
        try (InputStream stream = in) {
            byte[] bytes = stream.readAllBytes();
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, 0);
            return node;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean matchesAnyField(Map<String, Set<String>> allFields, List<String> candidates, String desc) {
        for (String name : candidates) {
            Set<String> descs = allFields.get(name);
            if (descs != null && descs.contains(desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAnyShadowMethod(Map<String, Set<String>> allMethods, List<String> candidates,
                                                  String desc, boolean loose) {
        int argCount = Type.getArgumentTypes(desc).length;
        for (String name : candidates) {
            Set<String> descs = allMethods.get(name);
            if (descs == null) {
                continue;
            }
            if (descs.contains(desc)) {
                return true;
            }
            if (loose) {
                for (String d : descs) {
                    if (Type.getArgumentTypes(d).length == argCount) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasCoerceOrObject(MethodNode method) {
        if (method.desc.contains("Ljava/lang/Object;")) {
            return true;
        }
        if (findAnnotation(method.visibleAnnotations, method.invisibleAnnotations, COERCE_DESC) != null) {
            return true;
        }
        if (method.visibleParameterAnnotations != null) {
            for (List<AnnotationNode> list : method.visibleParameterAnnotations) {
                if (findAnnotation(list, null, COERCE_DESC) != null) {
                    return true;
                }
            }
        }
        if (method.invisibleParameterAnnotations != null) {
            for (List<AnnotationNode> list : method.invisibleParameterAnnotations) {
                if (findAnnotation(null, list, COERCE_DESC) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> shadowCandidates(String memberName, AnnotationNode shadowAnn) {
        List<String> aliases = getStringList(shadowAnn, "aliases");
        if (aliases.isEmpty()) {
            return List.of(memberName);
        }
        List<String> all = new ArrayList<>(aliases.size() + 1);
        all.add(memberName);
        all.addAll(aliases);
        return all;
    }

    private static boolean isCrossMixinMethodSpec(String spec) {
        int paren = spec.indexOf('(');
        String name = paren > 0 ? spec.substring(0, paren) : spec;
        int dollar = name.indexOf('$');
        if (dollar <= 0 || dollar == name.length() - 1) {
            return false;
        }
        return !name.startsWith("lambda$") && !name.startsWith("access$");
    }

    private static String stripOwnerPrefix(String spec) {
        if (spec.startsWith("L")) {
            int semi = spec.indexOf(';');
            if (semi > 0 && semi + 1 < spec.length()) {
                return spec.substring(semi + 1);
            }
        }
        return spec;
    }

    private static AnnotationNode findAnnotation(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        if (visible != null) {
            for (AnnotationNode ann : visible) {
                if (desc.equals(ann.desc)) {
                    return ann;
                }
            }
        }
        if (invisible != null) {
            for (AnnotationNode ann : invisible) {
                if (desc.equals(ann.desc)) {
                    return ann;
                }
            }
        }
        return null;
    }

    private static List<AnnotationNode> allAnnotations(List<AnnotationNode> visible, List<AnnotationNode> invisible) {
        if (visible == null && invisible == null) {
            return List.of();
        }
        List<AnnotationNode> out = new ArrayList<>();
        if (visible != null) {
            out.addAll(visible);
        }
        if (invisible != null) {
            out.addAll(invisible);
        }
        return out;
    }

    private static Integer getIntValue(AnnotationNode ann, String key) {
        if (ann.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < ann.values.size(); i += 2) {
            if (key.equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof Integer val) {
                return val;
            }
        }
        return null;
    }

    private static String getStringValue(AnnotationNode ann, String key) {
        if (ann.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < ann.values.size(); i += 2) {
            if (key.equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof String val) {
                return val;
            }
        }
        return null;
    }

    private static List<String> getStringList(AnnotationNode ann, String key) {
        if (ann.values == null) {
            return List.of();
        }
        for (int i = 0; i + 1 < ann.values.size(); i += 2) {
            if (!key.equals(ann.values.get(i))) {
                continue;
            }
            Object v = ann.values.get(i + 1);
            if (v instanceof String s) {
                return List.of(s);
            }
            if (v instanceof List<?> list) {
                List<String> out = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item instanceof String s) {
                        out.add(s);
                    }
                }
                return out;
            }
        }
        return List.of();
    }

    private static List<AnnotationNode> getAnnotationList(AnnotationNode ann, String key) {
        if (ann.values == null) {
            return List.of();
        }
        for (int i = 0; i + 1 < ann.values.size(); i += 2) {
            if (!key.equals(ann.values.get(i))) {
                continue;
            }
            Object v = ann.values.get(i + 1);
            if (v instanceof AnnotationNode a) {
                return List.of(a);
            }
            if (v instanceof List<?> list) {
                List<AnnotationNode> out = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item instanceof AnnotationNode a) {
                        out.add(a);
                    }
                }
                return out;
            }
        }
        return List.of();
    }

    private static String simpleName(String className) {
        int dot = className.lastIndexOf('.');
        return dot >= 0 ? className.substring(dot + 1) : className;
    }

    private record HierarchyMembers(
        Map<String, Set<String>> allFields,
        Map<String, Set<String>> allMethods,
        Map<String, Set<String>> declaredMethods,
        Map<String, List<MethodNode>> declaredMethodNodes
    ) {
    }
}
