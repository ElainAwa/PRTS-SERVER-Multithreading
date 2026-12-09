/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.boot.asm;

import java.util.Arrays;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Extracts the native clock and the original caller successors around villager gossip. */
public final class PrtsVillagerGossip implements Implementer {
    private static final String ENTITY = "net/minecraft/world/entity/";
    private static final String AI = ENTITY + "ai/";
    private static final String BEHAVIOR = AI + "behavior/";
    private static final String VILLAGER = ENTITY + "npc/Villager";
    private static final String LEVEL = "Lnet/minecraft/server/level/ServerLevel;";
    private static final String LIVING = "L" + ENTITY + "LivingEntity;";
    private static final String VILLAGER_ARG = "L" + VILLAGER + ";";
    private static final String BRAIN_ARGS = LEVEL + LIVING;
    private static final String BRAIN_CURSOR = "(" + BRAIN_ARGS + "JLjava/util/Iterator;)V";
    private static final String GOSSIP_ARGS = LEVEL + VILLAGER_ARG + "J";
    private static final String PROGRAM = "io/izzel/arclight/common/prts/kernel/domain/entity/interaction/VillagerGossipProgram";
    private static final Handle LAMBDA = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory",
        "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
            + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
            + "Ljava/lang/invoke/CallSite;", false);

    @Override
    public boolean processClass(ClassNode node) {
        return switch (node.name) {
            case VILLAGER -> villager(node);
            case ENTITY + "Mob" -> caller(node, "prts$serverAiStepSuccessor",
                "(Lnet/minecraft/util/profiling/ProfilerFiller;)V", "customServerAiStep", "prts$afterGossipAi", 1);
            case AI + "Brain" -> brain(node);
            case BEHAVIOR + "GateBehavior" -> gate(node);
            case BEHAVIOR + "TradeWithVillager" -> caller(node, "tick", "(" + GOSSIP_ARGS + ")V",
                "gossip", "prts$afterGossipTrade", 6, "(" + GOSSIP_ARGS + VILLAGER_ARG + ")V");
            default -> false;
        };
    }

    private static boolean villager(ClassNode node) {
        MethodNode host = method(node, "gossip", "(" + GOSSIP_ARGS + ")V");
        MethodNode ai = method(node, "customServerAiStep", "()V");
        MethodInsnNode brainCall = uniqueCall(ai, "tick");
        MethodInsnNode transfer = uniqueCall(host, "transferFrom");
        MethodInsnNode golem = uniqueCall(host, "spawnGolemIfNeeded");
        if (transfer == null || golem == null || brainCall == null || !brainCall.owner.equals(AI + "Brain")
            || method(node, "prts$storeGossipTime", "(J)V") != null) return false;
        List<AbstractInsnNode> code = code(host);
        int first = code.indexOf(transfer) + 1;
        if (!clock(code, first, 0) || !clock(code, first + 3, 2)
            || code.indexOf(golem) != first + 10 || code.size() != first + 12) return false;
        MethodNode aiSuffix = tail(ai, brainCall, "prts$afterGossipBrain", "()V");
        if (aiSuffix == null) return false;
        MethodNode store = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC,
            "prts$storeGossipTime", "(J)V", null, null);
        store.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        store.instructions.add(new VarInsnNode(Opcodes.LLOAD, 1));
        store.instructions.add(code.get(first + 2).clone(null));
        store.instructions.add(new InsnNode(Opcodes.RETURN));
        MethodNode golemSuffix = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC,
            "prts$gossipGolem", "(" + LEVEL + "J)V", null, null);
        for (int i = first + 6; i <= first + 10; i++) {
            AbstractInsnNode insn = code.get(i).clone(null);
            if (insn instanceof VarInsnNode load && load.var == 3) load.var = 2;
            golemSuffix.instructions.add(insn);
        }
        golemSuffix.instructions.add(new InsnNode(Opcodes.RETURN));
        // The transfer operands start immediately after the guard; reserve the effect before touching them.
        int transferAt = first - 1;
        if (transferAt < 7 || !isVar(code.get(transferAt - 7), Opcodes.ALOAD, 0)) return false;
        InsnList prepare = gossipArgs();
        prepare.add(program("prepare", "(" + VILLAGER_ARG + GOSSIP_ARGS + ")V"));
        host.instructions.insertBefore(code.get(transferAt - 7), prepare);
        LabelNode inline = new LabelNode();
        InsnList hook = gossipArgs();
        hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
        hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
        hook.add(new VarInsnNode(Opcodes.LLOAD, 3));
        hook.add(lambda(node.name, golemSuffix.name, golemSuffix.desc));
        hook.add(program("capture", "(" + VILLAGER_ARG + GOSSIP_ARGS + "Ljava/lang/Runnable;)Z"));
        hook.add(new JumpInsnNode(Opcodes.IFEQ, inline));
        hook.add(new InsnNode(Opcodes.RETURN));
        hook.add(inline);
        host.instructions.insert(transfer, hook);
        for (int i = first + 6; i <= first + 10; i++) host.instructions.remove(code.get(i));
        var secondStore = new MethodInsnNode(Opcodes.INVOKEVIRTUAL, VILLAGER, store.name, store.desc, false);
        host.instructions.set(code.get(first + 2), new MethodInsnNode(Opcodes.INVOKEVIRTUAL, VILLAGER, store.name, store.desc, false));
        host.instructions.set(code.get(first + 5), secondStore);
        InsnList serialGolem = new InsnList();
        serialGolem.add(new VarInsnNode(Opcodes.ALOAD, 0));
        serialGolem.add(new VarInsnNode(Opcodes.ALOAD, 1));
        serialGolem.add(new VarInsnNode(Opcodes.LLOAD, 3));
        serialGolem.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, VILLAGER, golemSuffix.name, golemSuffix.desc, false));
        host.instructions.insert(secondStore, serialGolem);
        installCaller(node, ai, brainCall, aiSuffix, 2);
        node.interfaces.add(PROGRAM + "$Clock");
        replace(node, host);
        node.methods.add(framed(node, store));
        node.methods.add(framed(node, golemSuffix));
        return true;
    }

    private static boolean brain(ClassNode node) {
        MethodNode host = method(node, "tickEachRunningBehavior", "(" + BRAIN_ARGS + ")V");
        MethodInsnNode iterator = uniqueCall(host, "iterator");
        MethodInsnNode dispatch = uniqueCall(host, "tickOrStop");
        if (iterator == null || dispatch == null || !dispatch.owner.equals(BEHAVIOR + "BehaviorControl")) return false;
        List<AbstractInsnNode> code = code(host);
        AbstractInsnNode saved = code.get(code.indexOf(iterator) + 1);
        if (!isVar(saved, Opcodes.ASTORE, 5)) return false;
        MethodNode loop = tail(host, saved, "prts$gossipBrainLoop", BRAIN_CURSOR);
        if (loop == null) return false;
        MethodInsnNode child = uniqueCall(loop, "tickOrStop");
        LabelNode next = new LabelNode();
        InsnList afterChild = new InsnList();
        afterChild.add(program("suspended", "()Z"));
        afterChild.add(new JumpInsnNode(Opcodes.IFEQ, next));
        afterChild.add(lambdaArgs(node.name, loop));
        afterChild.add(program("deferBrain", "(Ljava/lang/Runnable;)V"));
        afterChild.add(callLayer("leave", 3));
        afterChild.add(new InsnNode(Opcodes.RETURN));
        afterChild.add(next);
        loop.instructions.insert(child, afterChild);
        for (AbstractInsnNode instruction : loop.instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.RETURN && instruction != next.getPrevious()) {
                if (instruction.getPrevious() instanceof MethodInsnNode call && call.name.equals("leave")) continue;
                loop.instructions.insertBefore(instruction, callLayer("leave", 3));
            }
        }
        loop.instructions.insert(callLayer("enter", 3));
        cut(host, saved);
        Implementer.loadArgs(host.instructions, loop, Type.getArgumentTypes(loop.desc), 0);
        host.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, loop.name, loop.desc, false));
        host.instructions.add(new InsnNode(Opcodes.RETURN));
        replace(node, host);
        node.methods.add(framed(node, loop));
        return true;
    }

    private static boolean gate(ClassNode node) {
        String descriptor = "(" + BRAIN_ARGS + "J)V";
        MethodNode host = method(node, "tickOrStop", descriptor);
        MethodInsnNode each = uniqueCall(host, "forEach");
        if (each == null || !each.owner.equals("java/util/stream/Stream")) return false;
        MethodNode suffix = tail(host, each, "prts$afterGossipGate", descriptor);
        if (suffix == null) return false;
        MethodInsnNode hook = program("gateEach", "(Ljava/util/stream/Stream;Ljava/util/function/Consumer;)V");
        host.instructions.set(each, hook);
        installCaller(node, host, hook, suffix, 4);
        return true;
    }

    private static boolean caller(ClassNode node, String name, String descriptor, String anchor, String suffix, int layer) {
        return caller(node, name, descriptor, anchor, suffix, layer, descriptor);
    }

    private static boolean caller(ClassNode node, String name, String descriptor, String anchor, String suffix,
                                  int layer, String suffixDescriptor) {
        MethodNode host = method(node, name, descriptor);
        MethodInsnNode call = uniqueCall(host, anchor);
        if (call == null || (layer == 6 && !call.owner.equals(VILLAGER))) return false;
        MethodNode tail = tail(host, call, suffix, suffixDescriptor);
        if (tail == null) return false;
        if (layer == 6) {
            MethodInsnNode gaze = uniqueCall(host, "lockGazeAndWalkToEachOther");
            List<AbstractInsnNode> code = code(host);
            int index = code.indexOf(gaze);
            if (index < 4 || !isVar(code.get(index - 4), Opcodes.ALOAD, 2)
                || !isVar(code.get(index - 3), Opcodes.ALOAD, 5)) return false;
            InsnList check = new InsnList();
            check.add(new VarInsnNode(Opcodes.ALOAD, 2));
            check.add(new VarInsnNode(Opcodes.ALOAD, 1));
            check.add(new VarInsnNode(Opcodes.ALOAD, 5));
            check.add(program("beforeTrade", "(" + VILLAGER_ARG + LEVEL + VILLAGER_ARG + ")V"));
            host.instructions.insertBefore(code.get(index - 4), check);
        }
        installCaller(node, host, call, tail, layer);
        return true;
    }

    private static void installCaller(ClassNode owner, MethodNode host, AbstractInsnNode anchor, MethodNode tail, int layer) {
        cut(host, anchor);
        for (AbstractInsnNode instruction : host.instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.RETURN) host.instructions.insertBefore(instruction, callLayer("leave", layer));
        }
        host.instructions.insert(callLayer("enter", layer));
        host.instructions.add(callLayer("leave", layer));
        LabelNode inline = new LabelNode();
        host.instructions.add(program("suspended", "()Z"));
        host.instructions.add(new JumpInsnNode(Opcodes.IFEQ, inline));
        host.instructions.add(lambdaArgs(owner.name, tail));
        host.instructions.add(new org.objectweb.asm.tree.IntInsnNode(Opcodes.BIPUSH, layer));
        host.instructions.add(program("deferSuffix", "(Ljava/lang/Runnable;I)V"));
        host.instructions.add(new InsnNode(Opcodes.RETURN));
        host.instructions.add(inline);
        Implementer.loadArgs(host.instructions, tail, Type.getArgumentTypes(tail.desc), 0);
        host.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, owner.name, tail.name, tail.desc, false));
        host.instructions.add(new InsnNode(Opcodes.RETURN));
        replace(owner, host);
        owner.methods.add(framed(owner, tail));
    }

    private static MethodNode tail(MethodNode host, AbstractInsnNode anchor, String name, String descriptor) {
        if (!host.tryCatchBlocks.isEmpty()) return null;
        java.util.Map<LabelNode, LabelNode> labels = new java.util.HashMap<>();
        for (AbstractInsnNode cursor = anchor.getNext(); cursor != null; cursor = cursor.getNext()) {
            if (cursor instanceof LabelNode label) labels.put(label, new LabelNode());
        }
        for (AbstractInsnNode cursor = host.instructions.getFirst(); cursor != anchor; cursor = cursor.getNext()) {
            if (cursor instanceof JumpInsnNode jump && labels.containsKey(jump.label)) return null;
        }
        MethodNode tail = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, name, descriptor, null, null);
        for (AbstractInsnNode cursor = anchor.getNext(); cursor != null; cursor = cursor.getNext()) {
            if (cursor instanceof JumpInsnNode jump && !labels.containsKey(jump.label)) return null;
            if (cursor instanceof org.objectweb.asm.tree.TableSwitchInsnNode
                || cursor instanceof org.objectweb.asm.tree.LookupSwitchInsnNode) return null;
            if (cursor.getOpcode() >= 0 || cursor instanceof LabelNode) tail.instructions.add(cursor.clone(labels));
        }
        if (tail.instructions.size() == 0) return null;
        return tail;
    }

    private static void cut(MethodNode method, AbstractInsnNode anchor) {
        while (anchor.getNext() != null) method.instructions.remove(anchor.getNext());
    }

    private static void replace(ClassNode node, MethodNode method) {
        method.localVariables = null;
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        node.methods.set(node.methods.indexOf(method), framed(node, method));
    }

    private static MethodNode framed(ClassNode node, MethodNode method) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override protected String getCommonSuperClass(String a, String b) {
                throw new IllegalStateException("unexpected reference merge in villager gossip continuation");
            }
        };
        writer.visit(node.version, node.access, node.name, node.signature, node.superName, node.interfaces.toArray(String[]::new));
        method.accept(writer);
        ClassNode framed = new ClassNode();
        new ClassReader(writer.toByteArray()).accept(framed, 0);
        return framed.methods.getFirst();
    }

    private static boolean clock(List<AbstractInsnNode> code, int index, int receiver) {
        return index >= 0 && code.size() > index + 2 && isVar(code.get(index), Opcodes.ALOAD, receiver)
            && isVar(code.get(index + 1), Opcodes.LLOAD, 3)
            && code.get(index + 2) instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
            && field.owner.equals(VILLAGER) && field.name.equals("lastGossipTime") && field.desc.equals("J");
    }

    private static InsnList gossipArgs() {
        InsnList list = new InsnList();
        list.add(new VarInsnNode(Opcodes.ALOAD, 0));
        list.add(new VarInsnNode(Opcodes.ALOAD, 1));
        list.add(new VarInsnNode(Opcodes.ALOAD, 2));
        list.add(new VarInsnNode(Opcodes.LLOAD, 3));
        return list;
    }

    private static InsnList lambdaArgs(String owner, MethodNode method) {
        var instructions = new InsnList();
        Implementer.loadArgs(instructions, method, Type.getArgumentTypes(method.desc), 0);
        instructions.add(lambda(owner, method.name, method.desc));
        return instructions;
    }

    private static AbstractInsnNode lambda(String owner, String name, String descriptor) {
        return new InvokeDynamicInsnNode("run", "(L" + owner + ";" + descriptor.substring(1, descriptor.indexOf(')'))
            + ")Ljava/lang/Runnable;", LAMBDA, Type.getMethodType("()V"),
            new Handle(Opcodes.H_INVOKESPECIAL, owner, name, descriptor, false), Type.getMethodType("()V"));
    }

    private static InsnList callLayer(String method, int layer) {
        var code = new InsnList();
        code.add(new org.objectweb.asm.tree.IntInsnNode(Opcodes.BIPUSH, layer));
        code.add(program(method, "(I)V"));
        return code;
    }

    private static MethodInsnNode program(String method, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, PROGRAM, method, desc, false);
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return PrtsAirBaseTick.method(node, name, desc);
    }

    private static boolean isVar(AbstractInsnNode insn, int opcode, int slot) {
        return insn instanceof VarInsnNode var && var.getOpcode() == opcode && var.var == slot;
    }

    private static MethodInsnNode uniqueCall(MethodNode host, String name) {
        if (host == null) return null;
        MethodInsnNode found = null;
        for (AbstractInsnNode insn : host.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.name.equals(name)) {
                if (found != null) return null;
                found = call;
            }
        }
        return found;
    }

    private static List<AbstractInsnNode> code(MethodNode host) {
        return Arrays.stream(host.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0).toList();
    }
}
