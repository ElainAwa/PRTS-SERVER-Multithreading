/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Read-only runtime ASM bytecode safety prover cached per class via ClassValue. Walks each
 * third-party class hierarchy up to core Minecraft classes (plus depth-1 static helper callees)
 * to distinguish stateless-local classes from stateful or host-only mod classes without mutating
 * bytecode or maintaining per-mod hardcoded lists. */
public final class RuntimeClassSafetyAnalyzer {

    /** Proven static-state safety classification for one third-party class. */
    public enum SafetyTier {
        /** No non-clinit static writes, no non-concurrent static collection mutations, and no
         * hazardous I/O, threading, reflection, or synchronous Bukkit calls. */
        LOCAL_STATELESS,
        /** Mutates static fields/collections or bytecode could not be inspected; requires lane
         * serialization (L1_LANE) for entities/BEs and stays conservative for vanilla AI. */
        MOD_STATEFUL,
        /** Performs hazardous host-only I/O, threading, reflective field writes, or Bukkit calls. */
        UNSAFE_HOST
    }

    /** Conservative entity-type entry guard detected in an EntityTickEvent listener method. */
    public enum EntityTargetFilter {
        ANY,
        LIVING_ONLY,
        PLAYER_ONLY
    }

    /** Cached analysis result for one loaded class. */
    public record Profile(SafetyTier tier, boolean writesStatic, boolean mutatesStaticCollection,
                          boolean hazardous, boolean bytecodeMissing) {
        public boolean isStatelessLocal() {
            return tier == SafetyTier.LOCAL_STATELESS;
        }
    }

    /** Snapshot of runtime class-analysis counters for diagnostics. */
    public record Stats(int analyzedClasses, int statelessClasses, int statefulClasses, int unsafeClasses) {
    }

    private static final int ASM_API = Opcodes.ASM9;
    private static final int MAX_SUPER_DEPTH = 16;
    private static final int MAX_STATIC_CALLEES_PER_CLASS = 24;

    private record MethodRef(String owner, String name, String desc) {
    }

    private record MethodEffect(boolean writesStatic, boolean mutatesStaticCol, boolean hazardous,
                                boolean eventUnsafe, Set<MethodRef> callees) {
        static final MethodEffect CLEAN = new MethodEffect(false, false, false, false, Set.of());
    }

    private static final Set<String> COLLECTION_MUTATORS = Set.of(
        "put", "putIfAbsent", "putAll", "remove", "clear", "add", "addAll",
        "set", "offer", "poll", "push", "pop", "compute", "computeIfAbsent", "merge", "replace");

    private static final Set<String> NON_CONCURRENT_COLLECTION_OWNERS = Set.of(
        "java/util/Map", "java/util/HashMap", "java/util/LinkedHashMap", "java/util/TreeMap",
        "java/util/IdentityHashMap", "java/util/WeakHashMap", "java/util/EnumMap",
        "java/util/List", "java/util/ArrayList", "java/util/LinkedList",
        "java/util/Set", "java/util/HashSet", "java/util/LinkedHashSet", "java/util/TreeSet",
        "java/util/Collection", "java/util/Queue", "java/util/Deque", "java/util/ArrayDeque",
        "it/unimi/dsi/fastutil/longs/Long2ObjectMap", "it/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/longs/Long2IntMap", "it/unimi/dsi/fastutil/longs/Long2IntOpenHashMap",
        "it/unimi/dsi/fastutil/longs/LongOpenHashSet", "it/unimi/dsi/fastutil/longs/LongSet",
        "it/unimi/dsi/fastutil/ints/Int2ObjectMap", "it/unimi/dsi/fastutil/ints/Int2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/objects/Object2IntOpenHashMap",
        "it/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap",
        "it/unimi/dsi/fastutil/objects/Object2ObjectArrayMap",
        "it/unimi/dsi/fastutil/objects/Object2BooleanOpenHashMap",
        "it/unimi/dsi/fastutil/objects/ObjectOpenHashSet");

    private static final AtomicInteger ANALYZED_COUNT = new AtomicInteger();
    private static final AtomicInteger STATELESS_COUNT = new AtomicInteger();
    private static final AtomicInteger STATEFUL_COUNT = new AtomicInteger();
    private static final AtomicInteger UNSAFE_COUNT = new AtomicInteger();

    private static final ConcurrentHashMap<String, SingleClassScan> CALLEE_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, java.util.Map<String, MethodEffect>> CALLEE_METHOD_CACHE =
        new ConcurrentHashMap<>();

    private static final ClassValue<Profile> PROFILE_CACHE = new ClassValue<>() {
        @Override
        protected Profile computeValue(Class<?> type) {
            return computeProfile(type);
        }
    };

    private RuntimeClassSafetyAnalyzer() {
    }

    /** Returns the cached static-safety profile for {@code type}. */
    public static Profile analyze(Class<?> type) {
        if (type == null || isTrustedCoreClassName(type.getName())) {
            return new Profile(SafetyTier.LOCAL_STATELESS, false, false, false, false);
        }
        return PROFILE_CACHE.get(type);
    }

    /** Returns true iff {@code type} is proven free of mutable static state and hazardous calls. */
    public static boolean isStatelessLocal(Class<?> type) {
        return analyze(type).isStatelessLocal();
    }

    /** Inspects an EntityTickEvent listener method's entry guard to detect whether non-LivingEntity
     * or non-Player entities unconditionally return before performing any work. */
    public static EntityTargetFilter detectEntityTargetFilter(Class<?> owner, String methodName,
                                                              String methodDesc, String eventInternalName) {
        if (owner == null || eventInternalName == null || eventInternalName.isEmpty()) {
            return EntityTargetFilter.ANY;
        }
        String internal = owner.getName().replace('.', '/');
        byte[] bytes = readClassBytes(owner.getClassLoader(), internal);
        if (bytes == null) {
            return EntityTargetFilter.ANY;
        }
        String exactKey = (methodName != null && methodDesc != null) ? (methodName + methodDesc) : null;
        String paramFragment = "L" + eventInternalName + ";";
        try {
            ClassReader reader = new ClassReader(bytes);
            final int[] matched = new int[1];
            final EntityTargetFilter[] combined = new EntityTargetFilter[]{null};
            reader.accept(new ClassVisitor(ASM_API) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                 String signature, String[] exceptions) {
                    if ("<clinit>".equals(name) || "<init>".equals(name)) {
                        return null;
                    }
                    boolean hit;
                    if (exactKey != null) {
                        hit = exactKey.equals(name + descriptor);
                    } else if (methodName != null) {
                        hit = methodName.equals(name) && descriptor != null && descriptor.contains(paramFragment);
                    } else {
                        hit = descriptor != null && descriptor.contains(paramFragment);
                    }
                    if (!hit) {
                        return null;
                    }
                    matched[0]++;
                    return new EntryEntityFilterVisitor(filter -> {
                        if (combined[0] == null) {
                            combined[0] = filter;
                        } else if (combined[0] != filter) {
                            if (combined[0] == EntityTargetFilter.ANY || filter == EntityTargetFilter.ANY) {
                                combined[0] = EntityTargetFilter.ANY;
                            } else {
                                combined[0] = EntityTargetFilter.LIVING_ONLY;
                            }
                        }
                    });
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return matched[0] > 0 && combined[0] != null ? combined[0] : EntityTargetFilter.ANY;
        } catch (Throwable ignored) {
            return EntityTargetFilter.ANY;
        }
    }

    private static final class EntryEntityFilterVisitor extends MethodVisitor {
        private static final String PLAYER_INTERNAL = "net/minecraft/world/entity/player/Player";
        private static final String SERVER_PLAYER_INTERNAL = "net/minecraft/server/level/ServerPlayer";
        private static final Set<String> LIVING_INTERNALS = Set.of(
            "net/minecraft/world/entity/LivingEntity",
            "net/minecraft/world/entity/Mob",
            "net/minecraft/world/entity/PathfinderMob",
            "net/minecraft/world/entity/AgeableMob",
            "net/minecraft/world/entity/animal/Animal",
            "net/minecraft/world/entity/TamableAnimal",
            "net/minecraft/world/entity/npc/AbstractVillager",
            "net/minecraft/world/entity/npc/Villager",
            "net/minecraft/world/entity/monster/Monster",
            "net/minecraft/world/entity/decoration/ArmorStand");
        private static final Set<String> PURE_GUARD_METHODS = Set.of(
            "level", "getCommandSenderWorld", "isClientSide", "isRemoved", "isAlive",
            "isSpectator", "isCanceled", "isEffectiveAi", "getType");

        private final java.util.function.Consumer<EntityTargetFilter> sink;
        private boolean frozen;
        private boolean sawGetEntity;
        private int preGuards;
        private EntityTargetFilter pendingType;
        private Label returnTargetLabel;
        private boolean awaitingImmediateReturn;
        private boolean atReturnTarget;
        private EntityTargetFilter detected = EntityTargetFilter.ANY;

        EntryEntityFilterVisitor(java.util.function.Consumer<EntityTargetFilter> sink) {
            super(ASM_API);
            this.sink = sink;
        }

        private void narrowTo(EntityTargetFilter candidate) {
            if (candidate == EntityTargetFilter.PLAYER_ONLY) {
                detected = EntityTargetFilter.PLAYER_ONLY;
            } else if (candidate == EntityTargetFilter.LIVING_ONLY && detected == EntityTargetFilter.ANY) {
                detected = EntityTargetFilter.LIVING_ONLY;
            }
        }

        @Override
        public void visitLabel(Label label) {
            if (returnTargetLabel != null && label == returnTargetLabel) {
                atReturnTarget = true;
            } else {
                atReturnTarget = false;
            }
            if (awaitingImmediateReturn) {
                awaitingImmediateReturn = false;
                pendingType = null;
                frozen = true;
            }
        }

        @Override
        public void visitInsn(int opcode) {
            if (atReturnTarget) {
                atReturnTarget = false;
                if (opcode == Opcodes.RETURN && pendingType != null) {
                    narrowTo(pendingType);
                }
                returnTargetLabel = null;
                pendingType = null;
                return;
            }
            if (awaitingImmediateReturn) {
                awaitingImmediateReturn = false;
                if (opcode == Opcodes.RETURN && pendingType != null) {
                    narrowTo(pendingType);
                    pendingType = null;
                } else {
                    pendingType = null;
                    frozen = true;
                }
            }
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean isInterface) {
            if (atReturnTarget || awaitingImmediateReturn) {
                atReturnTarget = false;
                awaitingImmediateReturn = false;
                returnTargetLabel = null;
                pendingType = null;
                frozen = true;
                return;
            }
            if (frozen) {
                return;
            }
            if ("getEntity".equals(name) && "()Lnet/minecraft/world/entity/Entity;".equals(desc)) {
                sawGetEntity = true;
                return;
            }
            if (PURE_GUARD_METHODS.contains(name) && desc != null && desc.startsWith("()")) {
                return;
            }
            frozen = true;
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
            if (atReturnTarget || awaitingImmediateReturn) {
                atReturnTarget = false;
                awaitingImmediateReturn = false;
                returnTargetLabel = null;
                pendingType = null;
            }
            if (opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC) {
                frozen = true;
            }
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            if (atReturnTarget || awaitingImmediateReturn) {
                atReturnTarget = false;
                awaitingImmediateReturn = false;
                returnTargetLabel = null;
                pendingType = null;
            }
            if (frozen || !sawGetEntity) {
                return;
            }
            if (opcode == Opcodes.INSTANCEOF) {
                if (PLAYER_INTERNAL.equals(type) || SERVER_PLAYER_INTERNAL.equals(type)) {
                    pendingType = EntityTargetFilter.PLAYER_ONLY;
                } else if (LIVING_INTERNALS.contains(type)) {
                    pendingType = EntityTargetFilter.LIVING_ONLY;
                }
            }
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            if (atReturnTarget || awaitingImmediateReturn) {
                atReturnTarget = false;
                awaitingImmediateReturn = false;
                returnTargetLabel = null;
                pendingType = null;
            }
            if (frozen) {
                return;
            }
            if (pendingType != null) {
                if (opcode == Opcodes.IFEQ) {
                    returnTargetLabel = label;
                    frozen = true;
                    return;
                }
                if (opcode == Opcodes.IFNE) {
                    awaitingImmediateReturn = true;
                    frozen = true;
                    return;
                }
            }
            if ((opcode == Opcodes.IFEQ || opcode == Opcodes.IFNE || opcode == Opcodes.IFNULL || opcode == Opcodes.IFNONNULL)
                && preGuards < 4) {
                preGuards++;
                return;
            }
            frozen = true;
        }

        @Override
        public void visitEnd() {
            sink.accept(detected);
        }
    }

    /** Analyzes only the subclass hierarchy above {@code stopSuperClassName} (plus depth-2 external
     * helper callees) to verify whether a third-party addon subclass preserves the safety guarantees
     * of a matched superclass topology rule. */
    public static Profile analyzeUntil(Class<?> type, String stopSuperClassName) {
        if (type == null) {
            return new Profile(SafetyTier.MOD_STATEFUL, false, false, false, true);
        }
        return computeSubclassProfile(type, stopSuperClassName);
    }

    private static Profile computeSubclassProfile(Class<?> type, String stopSuperClassName) {
        boolean writesStatic = false;
        boolean mutatesCol = false;
        boolean hazardous = false;
        boolean missing = false;
        Set<MethodRef> callees = new HashSet<>(8);
        ClassLoader loader = type.getClassLoader();
        Class<?> cur = type;
        int depth = 0;
        while (cur != null && cur != Object.class && depth < MAX_SUPER_DEPTH) {
            String name = cur.getName();
            if (isTrustedCoreClassName(name)
                || (stopSuperClassName != null && stopSuperClassName.equals(name))) {
                break;
            }
            String internal = name.replace('.', '/');
            java.util.Map<String, MethodEffect> methods = loadClassMethods(loader, internal);
            if (methods == null) {
                missing = true;
            } else {
                for (MethodEffect eff : methods.values()) {
                    writesStatic |= eff.writesStatic;
                    mutatesCol |= eff.mutatesStaticCol;
                    hazardous |= eff.hazardous;
                    for (MethodRef sub : eff.callees) {
                        if (callees.size() < MAX_STATIC_CALLEES_PER_CLASS * 2) {
                            callees.add(sub);
                        }
                    }
                }
            }
            cur = cur.getSuperclass();
            depth++;
        }
        if (!hazardous && !writesStatic && !mutatesCol && !missing && !callees.isEmpty()) {
            Set<MethodRef> visited = new HashSet<>(callees);
            int inspected = 0;
            for (MethodRef ref : callees) {
                if (++inspected > 48) {
                    writesStatic = true;
                    break;
                }
                MethodEffect eff = inspectCalleeMethod(loader, ref, false);
                if (eff == null) {
                    continue;
                }
                writesStatic |= eff.writesStatic;
                mutatesCol |= eff.mutatesStaticCol;
                hazardous |= eff.hazardous;
                if (hazardous || writesStatic || mutatesCol) {
                    break;
                }
                for (MethodRef depth2 : eff.callees) {
                    if (!visited.add(depth2)) {
                        continue;
                    }
                    if (++inspected > 48) {
                        writesStatic = true;
                        break;
                    }
                    MethodEffect eff2 = inspectCalleeMethod(loader, depth2, false);
                    if (eff2 == null) {
                        continue;
                    }
                    writesStatic |= eff2.writesStatic;
                    mutatesCol |= eff2.mutatesStaticCol;
                    hazardous |= eff2.hazardous;
                    if (hazardous || writesStatic || mutatesCol) {
                        break;
                    }
                }
                if (hazardous || writesStatic || mutatesCol) {
                    break;
                }
            }
        }
        SafetyTier tier;
        if (hazardous) {
            tier = SafetyTier.UNSAFE_HOST;
        } else if (writesStatic || mutatesCol || missing) {
            tier = SafetyTier.MOD_STATEFUL;
        } else {
            tier = SafetyTier.LOCAL_STATELESS;
        }
        return new Profile(tier, writesStatic, mutatesCol, hazardous, missing);
    }

    private static java.util.Map<String, MethodEffect> loadClassMethods(ClassLoader loader, String internalName) {
        java.util.Map<String, MethodEffect> methods = CALLEE_METHOD_CACHE.get(internalName);
        if (methods != null) {
            return methods.isEmpty() ? null : methods;
        }
        byte[] bytes = readClassBytes(loader, internalName);
        if (bytes == null) {
            CALLEE_METHOD_CACHE.put(internalName, java.util.Map.of());
            return null;
        }
        methods = scanClassMethods(bytes);
        CALLEE_METHOD_CACHE.put(internalName, methods == null ? java.util.Map.of() : methods);
        return methods;
    }

    /** Returns true iff the named event listener method accepting {@code eventInternalName}
     * (and its depth-1 non-core callees) is proven stateless-local. */
    public static boolean isEventMethodStatelessLocalByEvent(Class<?> owner, String methodName,
                                                             String eventInternalName) {
        if (owner == null || methodName == null || methodName.isEmpty()
                || eventInternalName == null || eventInternalName.isEmpty()) {
            return false;
        }
        if (isTrustedCoreClassName(owner.getName())) {
            return true;
        }
        String internal = owner.getName().replace('.', '/');
        byte[] bytes = readClassBytes(owner.getClassLoader(), internal);
        if (bytes == null) {
            return false;
        }
        String paramFragment = "L" + eventInternalName + ";";
        return scanEventMethods(bytes, internal, owner.getClassLoader(), null, methodName, paramFragment);
    }

    /** Returns true iff the specific event listener method (and its depth-1 non-core callees) is
     * proven free of static writes, listener-instance field writes, non-concurrent static
     * collections, and server-global/Bukkit/hazardous calls. */
    public static boolean isEventMethodStatelessLocal(Class<?> owner, String methodName, String methodDesc) {
        if (owner == null || methodName == null || methodDesc == null) {
            return false;
        }
        if (isTrustedCoreClassName(owner.getName())) {
            return true;
        }
        String internal = owner.getName().replace('.', '/');
        byte[] bytes = readClassBytes(owner.getClassLoader(), internal);
        if (bytes == null) {
            return false;
        }
        return scanEventMethods(bytes, internal, owner.getClassLoader(), methodName + methodDesc, null, null);
    }

    /** Returns true iff {@code owner} declares at least one method accepting {@code eventInternalName}
     * and every such method (and its depth-1 non-core callees) is proven stateless-local. Used for
     * synthetic lambda consumers whose generated bridge hides the target method name. */
    public static boolean areEventMethodsStatelessLocal(Class<?> owner, String eventInternalName) {
        if (owner == null || eventInternalName == null || eventInternalName.isEmpty()) {
            return false;
        }
        if (isTrustedCoreClassName(owner.getName())) {
            return true;
        }
        String internal = owner.getName().replace('.', '/');
        byte[] bytes = readClassBytes(owner.getClassLoader(), internal);
        if (bytes == null) {
            return false;
        }
        String paramFragment = "L" + eventInternalName + ";";
        return scanEventMethods(bytes, internal, owner.getClassLoader(), null, null, paramFragment);
    }

    private static boolean scanEventMethods(byte[] bytes, String selfInternal, ClassLoader loader,
                                            String exactKey, String matchMethodName,
                                            String paramFragment) {
        try {
            ClassReader reader = new ClassReader(bytes);
            final int[] matched = new int[1];
            final boolean[] unsafe = new boolean[1];
            final Set<MethodRef> callees = new HashSet<>(8);
            reader.accept(new ClassVisitor(ASM_API) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                 String signature, String[] exceptions) {
                    if ("<clinit>".equals(name) || "<init>".equals(name)) {
                        return null;
                    }
                    boolean targetMatch;
                    if (exactKey != null) {
                        targetMatch = exactKey.equals(name + descriptor);
                    } else if (matchMethodName != null) {
                        targetMatch = matchMethodName.equals(name)
                            && descriptor != null && descriptor.contains(paramFragment);
                    } else {
                        targetMatch = descriptor != null && descriptor.contains(paramFragment);
                    }
                    if (!targetMatch) {
                        return null;
                    }
                    matched[0]++;
                    return new MethodVisitor(ASM_API) {
                        private boolean loadedCol;
                        private boolean loadedArr;

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                            if (opcode == Opcodes.PUTSTATIC
                                    || (opcode == Opcodes.PUTFIELD && selfInternal.equals(owner))) {
                                unsafe[0] = true;
                            } else if (opcode == Opcodes.GETSTATIC) {
                                if (isNonConcurrentCollectionDescriptor(fDesc)) {
                                    loadedCol = true;
                                } else if (fDesc != null && fDesc.startsWith("[")) {
                                    loadedArr = true;
                                }
                            } else if (opcode == Opcodes.GETFIELD
                                    && owner != null && !isTrustedCoreInternalName(owner)
                                    && isNonConcurrentCollectionDescriptor(fDesc)) {
                                loadedCol = true;
                            }
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String indyName, String indyDesc,
                                                           Handle bsm, Object... bsmArgs) {
                            if (bsm != null && "java/lang/invoke/StringConcatFactory".equals(bsm.getOwner())) {
                                return;
                            }
                            if (bsm != null && "java/lang/invoke/LambdaMetafactory".equals(bsm.getOwner())
                                    && bsmArgs != null && bsmArgs.length >= 2 && bsmArgs[1] instanceof Handle impl) {
                                String implOwner = impl.getOwner();
                                if (implOwner != null && !isEventTrustedCoreInternalName(implOwner)) {
                                    if (callees.size() < 24) {
                                        callees.add(new MethodRef(implOwner, impl.getName(), impl.getDesc()));
                                    } else {
                                        unsafe[0] = true;
                                    }
                                }
                                return;
                            }
                            unsafe[0] = true;
                        }

                        @Override
                        public void visitInsn(int opcode) {
                            if (loadedArr && opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE) {
                                unsafe[0] = true;
                            }
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mName,
                                                    String mDesc, boolean isInterface) {
                            if (isEventUnsafeCall(owner, mName)
                                    || isOpaqueCallbackDispatch(opcode, owner, mName, isInterface)) {
                                unsafe[0] = true;
                                return;
                            }
                            if (loadedCol
                                    && NON_CONCURRENT_COLLECTION_OWNERS.contains(owner)
                                    && COLLECTION_MUTATORS.contains(mName)) {
                                unsafe[0] = true;
                                return;
                            }
                            if (owner != null && !isEventTrustedCoreInternalName(owner)) {
                                if (selfInternal.equals(owner) && name.equals(mName) && descriptor.equals(mDesc)) {
                                    return;
                                }
                                if (callees.size() < 24) {
                                    callees.add(new MethodRef(owner, mName, mDesc));
                                } else {
                                    unsafe[0] = true;
                                }
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (matched[0] == 0 || unsafe[0]) {
                return false;
            }
            Set<MethodRef> visited = new HashSet<>(callees);
            int inspected = 0;
            for (MethodRef ref : callees) {
                if (++inspected > 48) {
                    return false;
                }
                MethodEffect eff = inspectCalleeMethod(loader, ref, true);
                if (eff == null || eff.writesStatic || eff.mutatesStaticCol || eff.hazardous || eff.eventUnsafe) {
                    return false;
                }
                for (MethodRef depth2 : eff.callees) {
                    if (!visited.add(depth2)) {
                        continue;
                    }
                    if (++inspected > 48) {
                        return false;
                    }
                    MethodEffect eff2 = inspectCalleeMethod(loader, depth2, true);
                    if (eff2 == null || eff2.writesStatic || eff2.mutatesStaticCol
                            || eff2.hazardous || eff2.eventUnsafe) {
                        return false;
                    }
                    for (MethodRef depth3 : eff2.callees) {
                        if (!visited.add(depth3)) {
                            continue;
                        }
                        if (++inspected > 48) {
                            return false;
                        }
                        MethodEffect eff3 = inspectCalleeMethod(loader, depth3, true);
                        if (eff3 == null || eff3.writesStatic || eff3.mutatesStaticCol
                                || eff3.hazardous || eff3.eventUnsafe) {
                            return false;
                        }
                    }
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isOpaqueCallbackDispatch(int opcode, String owner, String name, boolean isInterface) {
        if (owner == null) {
            return false;
        }
        if (owner.startsWith("java/util/function/")
                || ("java/lang/Runnable".equals(owner) && "run".equals(name))
                || ("java/util/concurrent/Callable".equals(owner) && "call".equals(name))
                || "java/lang/invoke/MethodHandle".equals(owner)) {
            return true;
        }
        return (opcode == Opcodes.INVOKEINTERFACE || isInterface) && !isEventTrustedCoreInternalName(owner);
    }

    private static boolean isEventUnsafeCall(String owner, String name) {
        if (isHazardousCall(owner, name)) {
            return true;
        }
        return owner != null
            && (owner.startsWith("org/bukkit/")
                || owner.equals("net/minecraft/server/MinecraftServer")
                || owner.equals("net/minecraft/server/players/PlayerList"));
    }

    /** Returns diagnostic counters for runtime class safety analysis. */
    public static Stats stats() {
        return new Stats(
            ANALYZED_COUNT.get(),
            STATELESS_COUNT.get(),
            STATEFUL_COUNT.get(),
            UNSAFE_COUNT.get());
    }

    private static Profile computeProfile(Class<?> type) {
        boolean writesStatic = false;
        boolean mutatesCol = false;
        boolean hazardous = false;
        boolean missing = false;
        Set<MethodRef> externalStaticCallees = null;

        Class<?> cur = type;
        int depth = 0;
        while (cur != null && cur != Object.class && depth < MAX_SUPER_DEPTH) {
            String name = cur.getName();
            if (isTrustedCoreClassName(name)) {
                break;
            }
            SingleClassScan scan = scanLoadedClass(cur);
            if (scan == null) {
                missing = true;
            } else {
                writesStatic |= scan.writesStatic;
                mutatesCol |= scan.mutatesStaticCol;
                hazardous |= scan.hazardous;
                if (!scan.externalStaticCallees.isEmpty()) {
                    if (externalStaticCallees == null) {
                        externalStaticCallees = new HashSet<>(4);
                    }
                    externalStaticCallees.addAll(scan.externalStaticCallees);
                }
            }
            cur = cur.getSuperclass();
            depth++;
        }

        // Depth-1 method-level interprocedural check on third-party static helper calls so unrelated
        // init/registration methods on a helper class do not cause false MOD_STATEFUL demotions.
        if (!hazardous && !writesStatic && !mutatesCol && !missing && externalStaticCallees != null) {
            ClassLoader loader = type.getClassLoader();
            int checked = 0;
            for (MethodRef callee : externalStaticCallees) {
                if (checked >= MAX_STATIC_CALLEES_PER_CLASS) {
                    writesStatic = true;
                    break;
                }
                checked++;
                MethodEffect eff = inspectCalleeMethod(loader, callee, false);
                if (eff == null) {
                    missing = true;
                } else {
                    writesStatic |= eff.writesStatic;
                    mutatesCol |= eff.mutatesStaticCol;
                    hazardous |= eff.hazardous;
                }
                if (hazardous) {
                    break;
                }
            }
        }

        SafetyTier tier;
        if (hazardous) {
            tier = SafetyTier.UNSAFE_HOST;
            UNSAFE_COUNT.incrementAndGet();
        } else if (writesStatic || mutatesCol || missing) {
            tier = SafetyTier.MOD_STATEFUL;
            STATEFUL_COUNT.incrementAndGet();
        } else {
            tier = SafetyTier.LOCAL_STATELESS;
            STATELESS_COUNT.incrementAndGet();
        }
        ANALYZED_COUNT.incrementAndGet();
        return new Profile(tier, writesStatic, mutatesCol, hazardous, missing);
    }

    private static SingleClassScan scanLoadedClass(Class<?> type) {
        ClassLoader cl = type.getClassLoader();
        String internalName = type.getName().replace('.', '/');
        return scanByInternalName(cl, internalName);
    }

    private static SingleClassScan scanByInternalName(ClassLoader loader, String internalName) {
        if (internalName == null || internalName.isEmpty()) {
            return null;
        }
        if (isTrustedCoreInternalName(internalName)) {
            return SingleClassScan.CLEAN;
        }
        SingleClassScan cached = CALLEE_CACHE.get(internalName);
        if (cached != null) {
            return cached == SingleClassScan.MISSING ? null : cached;
        }
        byte[] bytes = readClassBytes(loader, internalName);
        if (bytes == null) {
            CALLEE_CACHE.put(internalName, SingleClassScan.MISSING);
            return null;
        }
        SingleClassScan scanned = scanBytes(bytes, internalName);
        CALLEE_CACHE.put(internalName, scanned == null ? SingleClassScan.MISSING : scanned);
        return scanned;
    }

    private static MethodEffect inspectCalleeMethod(ClassLoader loader, MethodRef ref, boolean strictEvent) {
        if (ref == null || ref.owner() == null || ref.owner().isEmpty()) {
            return null;
        }
        if (strictEvent ? isEventTrustedCoreInternalName(ref.owner()) : isTrustedCoreInternalName(ref.owner())) {
            return MethodEffect.CLEAN;
        }
        java.util.Map<String, MethodEffect> methods = CALLEE_METHOD_CACHE.get(ref.owner());
        if (methods == null) {
            byte[] bytes = readClassBytes(loader, ref.owner());
            if (bytes == null) {
                CALLEE_METHOD_CACHE.put(ref.owner(), java.util.Map.of());
                return null;
            }
            methods = scanClassMethods(bytes);
            CALLEE_METHOD_CACHE.put(ref.owner(), methods == null ? java.util.Map.of() : methods);
        }
        if (methods == null || methods.isEmpty()) {
            return null;
        }
        MethodEffect eff = methods.get(ref.name() + ref.desc());
        if (eff != null) {
            return eff;
        }
        if (strictEvent) {
            return null;
        }
        // Inherited static method or interface default: conservatively aggregate class scan.
        SingleClassScan fallback = scanByInternalName(loader, ref.owner());
        if (fallback == null) {
            return null;
        }
        return new MethodEffect(fallback.writesStatic, fallback.mutatesStaticCol, fallback.hazardous,
            false, Set.of());
    }

    private static java.util.Map<String, MethodEffect> scanClassMethods(byte[] bytes) {
        try {
            ClassReader reader = new ClassReader(bytes);
            String selfInternal = reader.getClassName();
            java.util.HashMap<String, MethodEffect> map = new java.util.HashMap<>();
            reader.accept(new ClassVisitor(ASM_API) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                                                 String signature, String[] exceptions) {
                    if ("<clinit>".equals(name)) {
                        return null;
                    }
                    String key = name + descriptor;
                    if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                        map.put(key, new MethodEffect(false, false, false, true, Set.of()));
                        return null;
                    }
                    return new MethodVisitor(ASM_API) {
                        private boolean wStatic;
                        private boolean mCol;
                        private boolean haz;
                        private boolean evtUnsafe;
                        private boolean loadedCol;
                        private boolean loadedArr;
                        private Set<MethodRef> subCallees;

                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                            if (opcode == Opcodes.PUTSTATIC) {
                                wStatic = true;
                            } else if (opcode == Opcodes.GETSTATIC) {
                                if (isNonConcurrentCollectionDescriptor(fDesc)) {
                                    loadedCol = true;
                                } else if (fDesc != null && fDesc.startsWith("[")) {
                                    loadedArr = true;
                                }
                            } else if (opcode == Opcodes.GETFIELD
                                    && owner != null && !isTrustedCoreInternalName(owner)
                                    && isNonConcurrentCollectionDescriptor(fDesc)) {
                                loadedCol = true;
                            }
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String indyName, String indyDesc,
                                                           Handle bsm, Object... bsmArgs) {
                            if (bsm != null && "java/lang/invoke/StringConcatFactory".equals(bsm.getOwner())) {
                                return;
                            }
                            if (bsm != null && "java/lang/invoke/LambdaMetafactory".equals(bsm.getOwner())
                                    && bsmArgs != null && bsmArgs.length >= 2 && bsmArgs[1] instanceof Handle impl) {
                                String implOwner = impl.getOwner();
                                if (implOwner != null && !isTrustedCoreInternalName(implOwner)) {
                                    if (subCallees == null) {
                                        subCallees = new HashSet<>(4);
                                    }
                                    if (subCallees.size() < 12) {
                                        subCallees.add(new MethodRef(implOwner, impl.getName(), impl.getDesc()));
                                    } else {
                                        evtUnsafe = true;
                                    }
                                }
                                return;
                            }
                            evtUnsafe = true;
                        }

                        @Override
                        public void visitInsn(int opcode) {
                            if (loadedArr && opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE) {
                                mCol = true;
                            }
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mName,
                                                    String mDesc, boolean isInterface) {
                            if (isHazardousCall(owner, mName)) {
                                haz = true;
                            }
                            if (isCrossEntityLookupCall(owner, mName, mDesc)) {
                                mCol = true;
                            }
                            if (isEventUnsafeCall(owner, mName)
                                    || isOpaqueCallbackDispatch(opcode, owner, mName, isInterface)) {
                                evtUnsafe = true;
                            }
                            if (loadedCol
                                    && NON_CONCURRENT_COLLECTION_OWNERS.contains(owner)
                                    && COLLECTION_MUTATORS.contains(mName)) {
                                mCol = true;
                            }
                            if (owner != null && !isEventTrustedCoreInternalName(owner)) {
                                if (selfInternal != null && selfInternal.equals(owner)
                                        && name.equals(mName) && descriptor.equals(mDesc)) {
                                    return;
                                }
                                if (subCallees == null) {
                                    subCallees = new HashSet<>(4);
                                }
                                if (subCallees.size() < 12) {
                                    subCallees.add(new MethodRef(owner, mName, mDesc));
                                } else {
                                    evtUnsafe = true;
                                }
                            }
                        }

                        @Override
                        public void visitEnd() {
                            Set<MethodRef> frozen = subCallees == null ? Set.of() : Set.copyOf(subCallees);
                            map.put(key, (wStatic || mCol || haz || evtUnsafe || !frozen.isEmpty())
                                ? new MethodEffect(wStatic, mCol, haz, evtUnsafe, frozen)
                                : MethodEffect.CLEAN);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return map;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] readClassBytes(ClassLoader loader, String internalName) {
        String res = internalName + ".class";
        try (InputStream is = loader != null
                ? loader.getResourceAsStream(res)
                : ClassLoader.getSystemResourceAsStream(res)) {
            if (is == null) {
                return null;
            }
            return is.readAllBytes();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static SingleClassScan scanBytes(byte[] bytes, String selfInternalName) {
        try {
            ClassReader reader = new ClassReader(bytes);
            ScannerVisitor visitor = new ScannerVisitor(selfInternalName);
            reader.accept(visitor, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return visitor.build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isTrustedCoreClassName(String dotName) {
        return dotName.startsWith("net.minecraft.")
            || dotName.startsWith("io.izzel.arclight.")
            || dotName.startsWith("java.")
            || dotName.startsWith("javax.")
            || dotName.startsWith("jdk.")
            || dotName.startsWith("com.mojang.")
            || dotName.startsWith("it.unimi.dsi.")
            || dotName.startsWith("com.google.")
            || dotName.startsWith("org.apache.")
            || dotName.startsWith("org.slf4j.")
            || dotName.startsWith("net.neoforged.");
    }

    private static boolean isEventTrustedCoreInternalName(String internal) {
        return internal.startsWith("net/minecraft/")
            || internal.startsWith("io/izzel/arclight/")
            || internal.startsWith("java/")
            || internal.startsWith("javax/")
            || internal.startsWith("jdk/")
            || internal.startsWith("com/mojang/")
            || internal.startsWith("it/unimi/dsi/")
            || internal.startsWith("com/google/")
            || internal.startsWith("org/apache/")
            || internal.startsWith("org/slf4j/")
            || internal.startsWith("net/neoforged/");
    }

    private static boolean isTrustedCoreInternalName(String internal) {
        return isEventTrustedCoreInternalName(internal)
            || ModIdentityResolver.isWhitelistedSharedLibrary(null, internal.replace('/', '.'));
    }

    private static boolean isHazardousCall(String owner, String name) {
        if (owner == null) {
            return false;
        }
        if (owner.startsWith("java/nio/file/Files")
                || owner.equals("java/io/FileOutputStream")
                || owner.equals("java/io/FileWriter")
                || owner.equals("java/io/RandomAccessFile")
                || owner.startsWith("java/net/Socket")
                || owner.startsWith("java/net/ServerSocket")
                || owner.startsWith("java/net/http/")
                || owner.equals("java/lang/ProcessBuilder")
                || owner.equals("java/util/concurrent/Executors")) {
            return true;
        }
        if (owner.equals("java/lang/Thread") && ("start".equals(name) || "<init>".equals(name))) {
            return true;
        }
        if (owner.equals("java/lang/reflect/Field") && name != null && name.startsWith("set")) {
            return true;
        }
        if (owner.equals("org/bukkit/plugin/PluginManager") && "callEvent".equals(name)) {
            return true;
        }
        return owner.equals("org/bukkit/Bukkit") && "dispatchCommand".equals(name);
    }

    /** Detects cross-chunk remote entity resolution by UUID (for example multi-part entity
     * head/body pairs) so those classes serialize inside their mod lane instead of running
     * concurrently across spatial checkerboard colors. */
    private static boolean isCrossEntityLookupCall(String owner, String name, String desc) {
        return "net/minecraft/server/level/ServerLevel".equals(owner)
            && "(Ljava/util/UUID;)Lnet/minecraft/world/entity/Entity;".equals(desc);
    }

    private static boolean isNonConcurrentCollectionDescriptor(String desc) {
        if (desc == null || !desc.startsWith("L") || !desc.endsWith(";")) {
            return false;
        }
        String internal = desc.substring(1, desc.length() - 1);
        return NON_CONCURRENT_COLLECTION_OWNERS.contains(internal);
    }

    static final class SingleClassScan {
        static final SingleClassScan CLEAN = new SingleClassScan(false, false, false, Set.of());
        static final SingleClassScan MISSING = new SingleClassScan(true, false, false, Set.of());

        final boolean writesStatic;
        final boolean mutatesStaticCol;
        final boolean hazardous;
        final Set<MethodRef> externalStaticCallees;

        SingleClassScan(boolean writesStatic, boolean mutatesStaticCol,
                        boolean hazardous, Set<MethodRef> externalStaticCallees) {
            this.writesStatic = writesStatic;
            this.mutatesStaticCol = mutatesStaticCol;
            this.hazardous = hazardous;
            this.externalStaticCallees = externalStaticCallees;
        }
    }

    private static final class ScannerVisitor extends ClassVisitor {
        private final String selfInternalName;
        private boolean writesStatic;
        private boolean mutatesStaticCol;
        private boolean hazardous;
        private Set<MethodRef> externalStaticCallees;

        ScannerVisitor(String selfInternalName) {
            super(ASM_API);
            this.selfInternalName = selfInternalName == null ? "" : selfInternalName;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor,
                                         String signature, String[] exceptions) {
            if ("<clinit>".equals(name)) {
                return null;
            }
            return new MethodVisitor(ASM_API) {
                private boolean loadedStaticCollection;
                private boolean loadedStaticArray;

                @Override
                public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                    if (opcode == Opcodes.PUTSTATIC) {
                        writesStatic = true;
                    } else if (opcode == Opcodes.GETSTATIC) {
                        if (isNonConcurrentCollectionDescriptor(fDesc)) {
                            loadedStaticCollection = true;
                        } else if (fDesc != null && fDesc.startsWith("[")) {
                            loadedStaticArray = true;
                        }
                    }
                }

                @Override
                public void visitInsn(int opcode) {
                    if (loadedStaticArray && opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE) {
                        mutatesStaticCol = true;
                    }
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String mName,
                                            String mDesc, boolean isInterface) {
                    if (isHazardousCall(owner, mName)) {
                        hazardous = true;
                    }
                    if (isCrossEntityLookupCall(owner, mName, mDesc)) {
                        mutatesStaticCol = true;
                    }
                    if (loadedStaticCollection
                            && NON_CONCURRENT_COLLECTION_OWNERS.contains(owner)
                            && COLLECTION_MUTATORS.contains(mName)) {
                        mutatesStaticCol = true;
                    }
                    if (opcode == Opcodes.INVOKESTATIC
                            && owner != null
                            && !owner.equals(selfInternalName)
                            && !isTrustedCoreInternalName(owner)) {
                        if (externalStaticCallees == null) {
                            externalStaticCallees = new HashSet<>(4);
                        }
                        if (externalStaticCallees.size() <= MAX_STATIC_CALLEES_PER_CLASS) {
                            externalStaticCallees.add(new MethodRef(owner, mName, mDesc));
                        }
                    }
                }
            };
        }

        SingleClassScan build() {
            return new SingleClassScan(writesStatic, mutatesStaticCol, hazardous,
                externalStaticCallees == null ? Set.of() : Set.copyOf(externalStaticCallees));
        }
    }
}
