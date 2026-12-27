/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.Interpreter;
import org.objectweb.asm.tree.analysis.Value;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntPredicate;

/** Authoritative inventory mutation epoch tracking and compact non-empty slot bitmaps for
 * zero-wait inventory trackers and fast non-empty vault scanning. */
public final class PrtsInventoryEpoch {

    private static final AtomicLong SOURCE_ID_GEN = new AtomicLong(1L);

    private static final String ITEM_STACK_HANDLER_CLASS = "net.neoforged.neoforge.items.ItemStackHandler";
    private static final String ITEM_STACK_HANDLER_INTERNAL = "net/neoforged/neoforge/items/ItemStackHandler";
    private static final String STACKS_DESC = "Lnet/minecraft/core/NonNullList;";
    private static final String ITEM_STACK_INTERNAL = "net/minecraft/world/item/ItemStack";
    private static final int MAX_CHAIN_DEPTH = 16;
    private static final String ITEM_VAULT_PREFIX = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity$";
    private static final String ITEM_SILO_PREFIX = "com.hlysine.create_connected.content.itemsilo.ItemSiloBlockEntity$";
    private static final String MINECOLONIES_API_RACK_INV = "com.minecolonies.api.tileentities.AbstractTileEntityRack$RackInventory";
    private static final String MINECOLONIES_CORE_RACK_INV = "com.minecolonies.core.tileentities.AbstractTileEntityRack$RackInventory";
    private static final String SAME_SIZE_COMBINED_CLASS = "com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper";

    private enum HandlerProof {
        NONE,
        EPOCH_ONLY,
        FULL_BITMAP
    }

    private static final ClassValue<HandlerProof> STACK_HANDLER_PROOF = new ClassValue<>() {
        @Override
        protected HandlerProof computeValue(Class<?> type) {
            return classifyItemStackHandler(type);
        }
    };

    private static final ClassValue<Boolean> AUTHORITATIVE_VANILLA_CONTAINER = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return checkAuthoritativeVanillaContainer(type);
        }
    };

    private static final ClassValue<Boolean> AUTHORITATIVE_COMBINED_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            return "net.neoforged.neoforge.items.wrapper.CombinedInvWrapper".equals(name)
                || SAME_SIZE_COMBINED_CLASS.equals(name);
        }
    };

    private PrtsInventoryEpoch() {
    }

    /** Implemented by containers and item handlers that maintain an authoritative mutation epoch. */
    public interface EpochTracked {

        long prts$epochId();

        long prts$inventoryEpoch();

        boolean prts$isEpochAuthoritative();

        void prts$bumpInventoryEpoch();
    }

    /** Marker implemented by verified third-party ItemStackHandler mixins whose mutation hooks are active. */
    public interface VerifiedExternalEpochHandler {
    }

    /** Implemented by handlers that must run an explicit callback when a menu mutates a stack in place. */
    public interface InPlaceSlotChangeBridge {

        void prts$onInPlaceSlotChanged(int slot);
    }

    /** Implemented by authoritative handlers that expose a compact ascending non-empty slot bitmap. */
    public interface NonEmptyBitmapHandler {

        boolean prts$bitmapReady();

        int prts$nextNonEmptySlot(int fromSlot);

        int prts$nonEmptyCount();

        void prts$invalidateBitmap();
    }

    /** Allocates a process-unique non-zero source identifier for an inventory instance. */
    public static long nextEpochSourceId() {
        return SOURCE_ID_GEN.getAndIncrement();
    }

    /** Mixes a child inventory epoch into a combined aggregate epoch without heap allocation. */
    public static long mixChildEpoch(long acc, long childEpoch) {
        long mixed = childEpoch + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return acc * 31L + (mixed ^ (mixed >>> 31));
    }

    /** Returns true only when the given ItemStackHandler runtime class is proven to route all slot
     * mutations through ItemStackHandler hooks or verified safe overrides. */
    public static boolean isAuthoritativeItemStackHandler(Class<?> type) {
        return type != null && STACK_HANDLER_PROOF.get(type) != HandlerProof.NONE;
    }

    /** Returns true only for exact whitelisted ItemStackHandler classes approved for SlotBitmap
     * tracking; ASM-proven third-party subclasses stay epoch-only and never auto-enable bitmaps. */
    public static boolean isBitmapCapableItemStackHandler(Class<?> type) {
        return type != null && STACK_HANDLER_PROOF.get(type) == HandlerProof.FULL_BITMAP;
    }

    /** Returns true only for vanilla container block entities and SimpleContainer without unknown
     * third-party overrides that might mutate slots silently. */
    public static boolean isAuthoritativeVanillaContainer(Class<?> type) {
        return type != null && AUTHORITATIVE_VANILLA_CONTAINER.get(type);
    }

    /** Returns true only for exact CombinedInvWrapper or Create SameSizeCombinedInvWrapper. */
    public static boolean isAuthoritativeCombinedClass(Class<?> type) {
        return type != null && AUTHORITATIVE_COMBINED_CLASS.get(type);
    }

    /** Returns true for exact whitelisted ItemStackHandler class names verified to route mutations safely. */
    public static boolean isWhitelistedItemStackHandlerName(String name) {
        return name != null && (ITEM_STACK_HANDLER_CLASS.equals(name)
            || name.startsWith(ITEM_VAULT_PREFIX)
            || name.startsWith(ITEM_SILO_PREFIX)
            || MINECOLONIES_API_RACK_INV.equals(name)
            || MINECOLONIES_CORE_RACK_INV.equals(name));
    }

    /** Notifies an underlying item handler that a container slot was mutated in place (e.g. menu merge). */
    public static void notifySlotChanged(Object handler) {
        notifySlotChanged(handler, -1);
    }

    /** Notifies an underlying item handler that {@code slotIndex} was mutated in place. */
    public static void notifySlotChanged(Object handler, int slotIndex) {
        if (handler instanceof InPlaceSlotChangeBridge bridge && slotIndex >= 0) {
            bridge.prts$onInPlaceSlotChanged(slotIndex);
        }
        if (handler instanceof NonEmptyBitmapHandler bmp) {
            bmp.prts$invalidateBitmap();
        } else if (handler instanceof EpochTracked et) {
            et.prts$bumpInventoryEpoch();
        }
    }

    private static final Set<String> STANDARD_MUTATORS = Set.of(
        "insertItem", "extractItem", "setStackInSlot", "setSize", "deserializeNBT");

    private static final Set<String> STACKS_MUTATORS = Set.of(
        "set", "clear", "add", "addAll", "remove", "removeAll", "retainAll",
        "replaceAll", "setAll", "sort", "removeIf", "removeFirst", "removeLast");

    private static final Set<String> ITEM_STACK_MUTATORS = Set.of(
        "grow", "shrink", "setCount", "consume", "split", "set", "remove",
        "applyComponents", "applyComponentsAndValidate", "setDamageValue",
        "hurtAndBreak", "enchant", "limitSize");

    private static final Set<String> FORBIDDEN_FIELD_TYPES = Set.of(
        "net.neoforged.neoforge.items.IItemHandler",
        "net.neoforged.neoforge.items.IItemHandlerModifiable",
        "net.neoforged.neoforge.items.ItemStackHandler",
        "net.minecraft.world.Container",
        "net.minecraft.core.NonNullList",
        "net.minecraft.world.item.ItemStack");

    private static final Set<String> ALLOWED_MUTATOR_SELF_CALLS = Set.of(
        "isItemValid", "getSlots", "getStackInSlot", "getSlotLimit", "validateSlotIndex",
        "insertItem", "extractItem", "setStackInSlot", "setSize", "onContentsChanged",
        "prts$bumpInventoryEpoch");

    private static HandlerProof classifyItemStackHandler(Class<?> type) {
        if (isWhitelistedItemStackHandlerName(type.getName())) {
            return HandlerProof.FULL_BITMAP;
        }
        return checkAuthoritativeItemStackHandler(type) ? HandlerProof.EPOCH_ONLY : HandlerProof.NONE;
    }

    private static boolean checkAuthoritativeItemStackHandler(Class<?> type) {
        if (isWhitelistedItemStackHandlerName(type.getName())) {
            return true;
        }
        List<Class<?>> chain = new ArrayList<>();
        boolean reachedBase = false;
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            if (ITEM_STACK_HANDLER_CLASS.equals(cur.getName())) {
                reachedBase = true;
                break;
            }
            if (chain.size() >= MAX_CHAIN_DEPTH) {
                return false;
            }
            chain.add(cur);
        }
        if (!reachedBase || chain.isEmpty()) {
            return false;
        }

        Set<String> chainInternals = new HashSet<>();
        chainInternals.add(ITEM_STACK_HANDLER_INTERNAL);
        List<ClassNode> nodes = new ArrayList<>(chain.size());
        for (Class<?> cur : chain) {
            String internal = cur.getName().replace('.', '/');
            chainInternals.add(internal);
            ClassNode cn = readClassNode(cur, internal);
            if (cn == null) {
                return false;
            }
            if (!auditDeclaredFields(cur, cn)) {
                return false;
            }
            nodes.add(cn);
        }

        boolean onContentsChangedReachesEpoch = checkOnContentsChangedReachesBase(nodes, chainInternals);
        for (ClassNode cn : nodes) {
            if (cn.methods == null) {
                continue;
            }
            for (MethodNode mn : cn.methods) {
                if ("<clinit>".equals(mn.name)) {
                    continue;
                }
                if ("getStackInSlot".equals(mn.name)) {
                    return false;
                }
                if ((mn.access & Opcodes.ACC_NATIVE) != 0) {
                    return false;
                }
                if ((mn.access & Opcodes.ACC_ABSTRACT) != 0) {
                    continue;
                }
                if (!verifyMethodSafety(cn, mn, chainInternals, onContentsChangedReachesEpoch)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static ClassNode readClassNode(Class<?> type, String internalName) {
        ClassLoader loader = type.getClassLoader();
        String resource = internalName + ".class";
        try (InputStream in = loader != null
                ? loader.getResourceAsStream(resource)
                : ClassLoader.getSystemResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            byte[] bytes = in.readAllBytes();
            ClassNode cn = new ClassNode();
            new ClassReader(bytes).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return cn;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean auditDeclaredFields(Class<?> type, ClassNode cn) {
        Set<String> syntheticFields = new HashSet<>();
        if (cn.fields != null) {
            for (FieldNode fn : cn.fields) {
                if ((fn.access & Opcodes.ACC_STATIC) != 0) {
                    continue;
                }
                if ((fn.access & Opcodes.ACC_SYNTHETIC) != 0) {
                    syntheticFields.add(fn.name);
                }
                if (isForbiddenFieldDescriptor(fn.desc, (fn.access & Opcodes.ACC_SYNTHETIC) == 0)) {
                    return false;
                }
            }
        }
        try {
            for (Field f : type.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                boolean isSynthetic = f.isSynthetic() || syntheticFields.contains(f.getName());
                if (isForbiddenRuntimeFieldType(f.getType(), !isSynthetic)) {
                    return false;
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return true;
    }

    private static boolean isForbiddenFieldDescriptor(String desc, boolean checkNameHint) {
        if (desc == null || desc.isEmpty()) {
            return true;
        }
        if (desc.startsWith("[")) {
            return desc.contains("L") || desc.startsWith("[[");
        }
        if (!desc.startsWith("L") || !desc.endsWith(";")) {
            return false;
        }
        String className = desc.substring(1, desc.length() - 1).replace('/', '.');
        if (FORBIDDEN_FIELD_TYPES.contains(className)) {
            return true;
        }
        if (checkNameHint) {
            String lower = className.toLowerCase(Locale.ROOT);
            if (lower.contains("itemhandler") || lower.contains("stackhandler")
                    || lower.contains("inventoryhandler") || lower.contains("storagehandler")
                    || lower.contains("slothandler") || lower.endsWith(".container")
                    || lower.endsWith(".inventory")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isForbiddenRuntimeFieldType(Class<?> fieldType, boolean checkNameHint) {
        if (fieldType == null) {
            return true;
        }
        if (fieldType.isPrimitive()) {
            return false;
        }
        if (fieldType.isArray()) {
            return !fieldType.getComponentType().isPrimitive();
        }
        if (Collection.class.isAssignableFrom(fieldType) || Map.class.isAssignableFrom(fieldType)) {
            return true;
        }
        if (hasForbiddenTypeInHierarchy(fieldType, 0)) {
            return true;
        }
        if (checkNameHint) {
            String lower = fieldType.getName().toLowerCase(Locale.ROOT);
            if (lower.contains("itemhandler") || lower.contains("stackhandler")
                    || lower.contains("inventoryhandler") || lower.contains("storagehandler")
                    || lower.contains("slothandler")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasForbiddenTypeInHierarchy(Class<?> type, int depth) {
        if (type == null || type == Object.class || depth > 12) {
            return false;
        }
        if (FORBIDDEN_FIELD_TYPES.contains(type.getName())) {
            return true;
        }
        for (Class<?> iface : type.getInterfaces()) {
            if (hasForbiddenTypeInHierarchy(iface, depth + 1)) {
                return true;
            }
        }
        return hasForbiddenTypeInHierarchy(type.getSuperclass(), depth + 1);
    }

    private static boolean checkOnContentsChangedReachesBase(List<ClassNode> nodes, Set<String> chainInternals) {
        for (int idx = 0; idx < nodes.size(); idx++) {
            ClassNode cn = nodes.get(idx);
            MethodNode override = findMethod(cn, "onContentsChanged", "(I)V");
            if (override == null) {
                continue;
            }
            if ((override.access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) != 0) {
                return false;
            }
            boolean[] callsEpochOrSuper = new boolean[override.instructions.size()];
            boolean callsSuperOnContents = false;
            for (int i = 0; i < override.instructions.size(); i++) {
                AbstractInsnNode insn = override.instructions.get(i);
                if (insn instanceof MethodInsnNode min) {
                    if ("prts$bumpInventoryEpoch".equals(min.name) && "()V".equals(min.desc)) {
                        callsEpochOrSuper[i] = true;
                    } else if (min.getOpcode() == Opcodes.INVOKESPECIAL
                            && "onContentsChanged".equals(min.name) && "(I)V".equals(min.desc)
                            && chainInternals.contains(min.owner)) {
                        callsEpochOrSuper[i] = true;
                        callsSuperOnContents = true;
                    }
                }
            }
            if (!methodAlwaysExecutesBeforeReturn(override, callsEpochOrSuper)) {
                return false;
            }
            if (!callsSuperOnContents) {
                return true;
            }
        }
        return true;
    }

    private static MethodNode findMethod(ClassNode cn, String name, String desc) {
        if (cn.methods == null) {
            return null;
        }
        for (MethodNode mn : cn.methods) {
            if (name.equals(mn.name) && desc.equals(mn.desc)) {
                return mn;
            }
        }
        return null;
    }

    private enum TaintValue implements Value {
        UNINIT(1),
        OTHER_1(1),
        OTHER_2(2),
        THIS(1),
        STACKS_REF(1),
        STACKS_ELEM(1);

        private final int size;

        TaintValue(int size) {
            this.size = size;
        }

        @Override
        public int getSize() {
            return size;
        }
    }

    private static boolean verifyMethodSafety(ClassNode owner, MethodNode mn,
                                              Set<String> chainInternals,
                                              boolean onContentsChangedReachesEpoch) {
        int n = mn.instructions.size();
        if (n == 0) {
            return true;
        }
        boolean isCtor = "<init>".equals(mn.name);
        boolean isStandardMutator = !isCtor && STANDARD_MUTATORS.contains(mn.name);
        IdentityHashMap<AbstractInsnNode, Integer> indexMap = new IdentityHashMap<>(n * 2);
        for (int i = 0; i < n; i++) {
            indexMap.put(mn.instructions.get(i), i);
        }

        boolean[] writesStacks = new boolean[n];
        boolean[] clearsDirty = new boolean[n];
        boolean[] flags = new boolean[4]; // 0=escaped, 1=delegatesSuperSame, 2=callsUnknownSelf, 3=passedThisExt

        Interpreter<TaintValue> interpreter = new Interpreter<>(Opcodes.ASM9) {
            @Override
            public TaintValue newValue(Type type) {
                if (type == null) {
                    return TaintValue.UNINIT;
                }
                if (type == Type.VOID_TYPE) {
                    return null;
                }
                return type.getSize() == 2 ? TaintValue.OTHER_2 : TaintValue.OTHER_1;
            }

            @Override
            public TaintValue newParameterValue(boolean isInstanceMethod, int local, Type type) {
                if (isInstanceMethod && local == 0) {
                    return TaintValue.THIS;
                }
                return newValue(type);
            }

            @Override
            public TaintValue newOperation(AbstractInsnNode insn) {
                return switch (insn.getOpcode()) {
                    case Opcodes.LCONST_0, Opcodes.LCONST_1, Opcodes.DCONST_0, Opcodes.DCONST_1 -> TaintValue.OTHER_2;
                    case Opcodes.LDC -> {
                        Object cst = ((org.objectweb.asm.tree.LdcInsnNode) insn).cst;
                        if (cst instanceof Long || cst instanceof Double) {
                            yield TaintValue.OTHER_2;
                        }
                        if (cst instanceof org.objectweb.asm.ConstantDynamic cd
                                && Type.getType(cd.getDescriptor()).getSize() == 2) {
                            yield TaintValue.OTHER_2;
                        }
                        yield TaintValue.OTHER_1;
                    }
                    case Opcodes.GETSTATIC -> newValue(Type.getType(((FieldInsnNode) insn).desc));
                    default -> TaintValue.OTHER_1;
                };
            }

            @Override
            public TaintValue copyOperation(AbstractInsnNode insn, TaintValue value) {
                return value;
            }

            @Override
            public TaintValue unaryOperation(AbstractInsnNode insn, TaintValue value) {
                return switch (insn.getOpcode()) {
                    case Opcodes.GETFIELD -> {
                        FieldInsnNode fin = (FieldInsnNode) insn;
                        if (chainInternals.contains(fin.owner) && "stacks".equals(fin.name)
                                && STACKS_DESC.equals(fin.desc)) {
                            yield TaintValue.STACKS_REF;
                        }
                        yield newValue(Type.getType(fin.desc));
                    }
                    case Opcodes.PUTSTATIC -> {
                        if (value == TaintValue.STACKS_REF) {
                            flags[0] = true;
                        }
                        yield null;
                    }
                    case Opcodes.CHECKCAST -> (value == TaintValue.STACKS_REF || value == TaintValue.STACKS_ELEM)
                        ? value : TaintValue.OTHER_1;
                    case Opcodes.I2L, Opcodes.I2D, Opcodes.F2L, Opcodes.F2D,
                         Opcodes.LNEG, Opcodes.DNEG, Opcodes.L2D, Opcodes.D2L -> TaintValue.OTHER_2;
                    case Opcodes.IFEQ, Opcodes.IFNE, Opcodes.IFLT, Opcodes.IFGE, Opcodes.IFGT, Opcodes.IFLE,
                         Opcodes.IFNULL, Opcodes.IFNONNULL, Opcodes.TABLESWITCH, Opcodes.LOOKUPSWITCH,
                         Opcodes.ATHROW, Opcodes.MONITORENTER, Opcodes.MONITOREXIT -> null;
                    default -> TaintValue.OTHER_1;
                };
            }

            @Override
            public TaintValue binaryOperation(AbstractInsnNode insn, TaintValue v1, TaintValue v2) {
                int op = insn.getOpcode();
                if (op == Opcodes.PUTFIELD) {
                    FieldInsnNode fin = (FieldInsnNode) insn;
                    if (v2 == TaintValue.STACKS_REF) {
                        flags[0] = true;
                    }
                    if (!isCtor && chainInternals.contains(fin.owner) && "stacks".equals(fin.name)) {
                        Integer idx = indexMap.get(insn);
                        if (idx != null) {
                            writesStacks[idx] = true;
                        }
                    }
                    return null;
                }
                return switch (op) {
                    case Opcodes.LALOAD, Opcodes.DALOAD, Opcodes.LADD, Opcodes.DADD,
                         Opcodes.LSUB, Opcodes.DSUB, Opcodes.LMUL, Opcodes.DMUL,
                         Opcodes.LDIV, Opcodes.DDIV, Opcodes.LREM, Opcodes.DREM,
                         Opcodes.LSHL, Opcodes.LSHR, Opcodes.LUSHR, Opcodes.LAND,
                         Opcodes.LOR, Opcodes.LXOR -> TaintValue.OTHER_2;
                    case Opcodes.IF_ICMPEQ, Opcodes.IF_ICMPNE, Opcodes.IF_ICMPLT, Opcodes.IF_ICMPGE,
                         Opcodes.IF_ICMPGT, Opcodes.IF_ICMPLE, Opcodes.IF_ACMPEQ, Opcodes.IF_ACMPNE -> null;
                    default -> TaintValue.OTHER_1;
                };
            }

            @Override
            public TaintValue ternaryOperation(AbstractInsnNode insn, TaintValue v1, TaintValue v2, TaintValue v3) {
                if (insn.getOpcode() == Opcodes.AASTORE && v3 == TaintValue.STACKS_REF) {
                    flags[0] = true;
                }
                return null;
            }

            @Override
            public TaintValue naryOperation(AbstractInsnNode insn, List<? extends TaintValue> values) {
                if (insn instanceof MultiANewArrayInsnNode) {
                    return TaintValue.OTHER_1;
                }
                if (insn instanceof InvokeDynamicInsnNode indy) {
                    for (TaintValue v : values) {
                        if (v == TaintValue.STACKS_REF) {
                            flags[0] = true;
                        } else if (v == TaintValue.THIS) {
                            flags[3] = true;
                        }
                    }
                    return newValue(Type.getReturnType(indy.desc));
                }
                MethodInsnNode min = (MethodInsnNode) insn;
                boolean isStatic = min.getOpcode() == Opcodes.INVOKESTATIC;
                int argStart = isStatic ? 0 : 1;
                for (int i = argStart; i < values.size(); i++) {
                    TaintValue v = values.get(i);
                    if (v == TaintValue.STACKS_REF) {
                        flags[0] = true;
                    } else if (v == TaintValue.THIS) {
                        flags[3] = true;
                    }
                }
                if (!isStatic && !values.isEmpty()) {
                    TaintValue recv = values.get(0);
                    Integer idx = indexMap.get(insn);
                    if (recv == TaintValue.STACKS_REF) {
                        if ("size".equals(min.name) && "()I".equals(min.desc)
                                || "isEmpty".equals(min.name) && "()Z".equals(min.desc)) {
                            return newValue(Type.getReturnType(min.desc));
                        }
                        if ("get".equals(min.name) && "(I)Ljava/lang/Object;".equals(min.desc)) {
                            return TaintValue.STACKS_ELEM;
                        }
                        if (STACKS_MUTATORS.contains(min.name)) {
                            if (!isCtor && idx != null) {
                                writesStacks[idx] = true;
                            }
                            return newValue(Type.getReturnType(min.desc));
                        }
                        flags[0] = true;
                        return newValue(Type.getReturnType(min.desc));
                    }
                    if (recv == TaintValue.STACKS_ELEM
                            && ITEM_STACK_INTERNAL.equals(min.owner)
                            && ITEM_STACK_MUTATORS.contains(min.name)) {
                        if (!isCtor && idx != null) {
                            writesStacks[idx] = true;
                        }
                    }
                    if (recv == TaintValue.THIS) {
                        if ("prts$bumpInventoryEpoch".equals(min.name) && "()V".equals(min.desc)) {
                            if (idx != null) {
                                clearsDirty[idx] = true;
                            }
                        } else if ("onContentsChanged".equals(min.name) && "(I)V".equals(min.desc)) {
                            boolean directBaseSuper = min.getOpcode() == Opcodes.INVOKESPECIAL
                                && ITEM_STACK_HANDLER_INTERNAL.equals(min.owner);
                            if ((directBaseSuper || onContentsChangedReachesEpoch) && idx != null) {
                                clearsDirty[idx] = true;
                            }
                        }
                        if (isStandardMutator) {
                            if (min.getOpcode() == Opcodes.INVOKESPECIAL
                                    && chainInternals.contains(min.owner)
                                    && min.name.equals(mn.name) && min.desc.equals(mn.desc)) {
                                flags[1] = true;
                            } else if (!ALLOWED_MUTATOR_SELF_CALLS.contains(min.name)) {
                                flags[2] = true;
                            }
                        }
                    }
                }
                return newValue(Type.getReturnType(min.desc));
            }

            @Override
            public void returnOperation(AbstractInsnNode insn, TaintValue value, TaintValue expected) {
                if (value == TaintValue.STACKS_REF) {
                    flags[0] = true;
                }
            }

            @Override
            public TaintValue merge(TaintValue v1, TaintValue v2) {
                if (v1 == v2) {
                    return v1;
                }
                if (v1 == TaintValue.UNINIT || v2 == TaintValue.UNINIT || v1.getSize() != v2.getSize()) {
                    return TaintValue.UNINIT;
                }
                if (v1 == TaintValue.STACKS_REF || v2 == TaintValue.STACKS_REF) {
                    return TaintValue.STACKS_REF;
                }
                if (v1 == TaintValue.STACKS_ELEM || v2 == TaintValue.STACKS_ELEM) {
                    return TaintValue.STACKS_ELEM;
                }
                return v1.getSize() == 2 ? TaintValue.OTHER_2 : TaintValue.OTHER_1;
            }
        };

        Frame<TaintValue>[] frames;
        try {
            frames = new Analyzer<>(interpreter).analyze(owner.name, mn);
        } catch (Throwable ignored) {
            return false;
        }
        if (flags[0]) {
            return false;
        }
        if (isCtor) {
            return true;
        }

        boolean anyWrite = false;
        for (int i = 0; i < n; i++) {
            if (frames[i] != null && writesStacks[i]) {
                anyWrite = true;
                break;
            }
        }
        if (anyWrite && hasDirtyReturnPath(mn, frames, writesStacks, clearsDirty)) {
            return false;
        }
        if (isStandardMutator && !anyWrite && !flags[1] && (flags[2] || flags[3])) {
            return false;
        }
        return true;
    }

    private static boolean hasDirtyReturnPath(MethodNode mn, Frame<TaintValue>[] frames,
                                              boolean[] writesStacks, boolean[] clearsDirty) {
        int n = mn.instructions.size();
        int[][] succ = buildSuccessors(mn);
        boolean[] dirtyIn = new boolean[n];
        boolean[] visited = new boolean[n];
        ArrayDeque<Integer> work = new ArrayDeque<>();
        visited[0] = true;
        work.add(0);
        while (!work.isEmpty()) {
            int i = work.poll();
            if (frames != null && frames[i] == null) {
                continue;
            }
            boolean d = dirtyIn[i];
            if (writesStacks[i]) {
                d = true;
            }
            if (clearsDirty[i]) {
                d = false;
            }
            if (isNormalReturn(mn.instructions.get(i).getOpcode()) && d) {
                return true;
            }
            for (int next : succ[i]) {
                if (next < 0 || next >= n) {
                    continue;
                }
                if (!visited[next] || (d && !dirtyIn[next])) {
                    visited[next] = true;
                    if (d) {
                        dirtyIn[next] = true;
                    }
                    work.add(next);
                }
            }
        }
        return false;
    }

    private static boolean methodAlwaysExecutesBeforeReturn(MethodNode mn, boolean[] requiredOp) {
        int n = mn.instructions.size();
        if (n == 0) {
            return false;
        }
        int[][] succ = buildSuccessors(mn);
        boolean[] missingIn = new boolean[n];
        boolean[] visited = new boolean[n];
        ArrayDeque<Integer> work = new ArrayDeque<>();
        visited[0] = true;
        missingIn[0] = true;
        work.add(0);
        while (!work.isEmpty()) {
            int i = work.poll();
            boolean missing = missingIn[i] && !requiredOp[i];
            if (isNormalReturn(mn.instructions.get(i).getOpcode()) && missing) {
                return false;
            }
            for (int next : succ[i]) {
                if (next < 0 || next >= n) {
                    continue;
                }
                if (!visited[next] || (missing && !missingIn[next])) {
                    visited[next] = true;
                    if (missing) {
                        missingIn[next] = true;
                    }
                    work.add(next);
                }
            }
        }
        return true;
    }

    private static int[][] buildSuccessors(MethodNode mn) {
        int n = mn.instructions.size();
        IdentityHashMap<LabelNode, Integer> labelIdx = new IdentityHashMap<>();
        for (int i = 0; i < n; i++) {
            if (mn.instructions.get(i) instanceof LabelNode ln) {
                labelIdx.put(ln, i);
            }
        }
        List<List<Integer>> adj = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            List<Integer> list = new ArrayList<>(2);
            AbstractInsnNode insn = mn.instructions.get(i);
            int op = insn.getOpcode();
            boolean fallsThrough = op != Opcodes.GOTO && op != Opcodes.ATHROW
                && op != Opcodes.TABLESWITCH && op != Opcodes.LOOKUPSWITCH
                && op != Opcodes.RET && !isNormalReturn(op);
            if (fallsThrough && i + 1 < n) {
                list.add(i + 1);
            }
            if (insn instanceof JumpInsnNode jin) {
                Integer target = labelIdx.get(jin.label);
                if (target != null) {
                    list.add(target);
                }
            } else if (insn instanceof TableSwitchInsnNode tsin) {
                Integer dflt = labelIdx.get(tsin.dflt);
                if (dflt != null) {
                    list.add(dflt);
                }
                for (LabelNode ln : tsin.labels) {
                    Integer target = labelIdx.get(ln);
                    if (target != null) {
                        list.add(target);
                    }
                }
            } else if (insn instanceof LookupSwitchInsnNode lsin) {
                Integer dflt = labelIdx.get(lsin.dflt);
                if (dflt != null) {
                    list.add(dflt);
                }
                for (LabelNode ln : lsin.labels) {
                    Integer target = labelIdx.get(ln);
                    if (target != null) {
                        list.add(target);
                    }
                }
            }
            adj.add(list);
        }
        if (mn.tryCatchBlocks != null) {
            for (TryCatchBlockNode tcb : mn.tryCatchBlocks) {
                Integer start = labelIdx.get(tcb.start);
                Integer end = labelIdx.get(tcb.end);
                Integer handler = labelIdx.get(tcb.handler);
                if (start != null && end != null && handler != null) {
                    for (int i = start; i < end && i < n; i++) {
                        adj.get(i).add(handler);
                    }
                }
            }
        }
        int[][] out = new int[n][];
        for (int i = 0; i < n; i++) {
            List<Integer> list = adj.get(i);
            int[] arr = new int[list.size()];
            for (int j = 0; j < list.size(); j++) {
                arr[j] = list.get(j);
            }
            out[i] = arr;
        }
        return out;
    }

    private static boolean isNormalReturn(int opcode) {
        return opcode == Opcodes.RETURN || opcode == Opcodes.IRETURN || opcode == Opcodes.LRETURN
            || opcode == Opcodes.FRETURN || opcode == Opcodes.DRETURN || opcode == Opcodes.ARETURN;
    }

    private static boolean checkAuthoritativeVanillaContainer(Class<?> type) {
        String name = type.getName();
        if ("net.minecraft.world.SimpleContainer".equals(name)) {
            return true;
        }
        return name.startsWith("net.minecraft.world.level.block.entity.");
    }

    /** Compact bitset tracking non-empty slots in ascending slot order via trailing-zero scan. */
    public static final class SlotBitmap {

        private static final long[] EMPTY_WORDS = new long[0];

        private long[] words = EMPTY_WORDS;
        private int slotCount;
        private volatile boolean valid;

        public boolean isValid() {
            return this.valid;
        }

        public void invalidate() {
            this.valid = false;
        }

        public void rebuild(int slots, IntPredicate nonEmptyPredicate) {
            int n = Math.max(0, slots);
            int wordCount = (n + 63) >>> 6;
            long[] next = wordCount == 0 ? EMPTY_WORDS : new long[wordCount];
            for (int i = 0; i < n; i++) {
                if (nonEmptyPredicate.test(i)) {
                    next[i >>> 6] |= (1L << (i & 63));
                }
            }
            this.words = next;
            this.slotCount = n;
            this.valid = true;
        }

        public void updateSlot(int slot, boolean nonEmpty) {
            if (!this.valid) {
                return;
            }
            if (slot < 0 || slot >= this.slotCount) {
                this.valid = false;
                return;
            }
            int wordIdx = slot >>> 6;
            long bit = 1L << (slot & 63);
            if (nonEmpty) {
                this.words[wordIdx] |= bit;
            } else {
                this.words[wordIdx] &= ~bit;
            }
        }

        public int nextNonEmptySlot(int fromSlot) {
            if (!this.valid || fromSlot >= this.slotCount) {
                return -1;
            }
            int start = Math.max(0, fromSlot);
            long[] arr = this.words;
            int wordIdx = start >>> 6;
            if (wordIdx >= arr.length) {
                return -1;
            }
            long word = arr[wordIdx] & (~0L << (start & 63));
            while (true) {
                if (word != 0L) {
                    int slot = (wordIdx << 6) + Long.numberOfTrailingZeros(word);
                    return slot < this.slotCount ? slot : -1;
                }
                wordIdx++;
                if (wordIdx >= arr.length) {
                    return -1;
                }
                word = arr[wordIdx];
            }
        }

        public int nonEmptyCount() {
            if (!this.valid) {
                return 0;
            }
            long[] arr = this.words;
            int count = 0;
            for (int i = 0; i < arr.length; i++) {
                count += Long.bitCount(arr[i]);
            }
            return count;
        }
    }
}
