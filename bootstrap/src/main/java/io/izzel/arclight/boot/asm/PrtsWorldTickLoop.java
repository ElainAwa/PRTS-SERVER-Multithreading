package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.Arrays;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;

final class PrtsWorldTickLoop {
    private static final String SERVER = "net/minecraft/server/MinecraftServer";
    private static final String LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String WORLD_ARRAY = "[L" + LEVEL + ";";
    private static final String SUPPLIER_TYPE = "java/util/function/BooleanSupplier";
    private static final String SUPPLIER = "L" + SUPPLIER_TYPE + ";";
    private static final String CONSUMER = "Ljava/util/function/Consumer;";
    private static final String THROWABLE = "java/lang/Throwable";
    private static final String FRAME = "io/izzel/arclight/common/prts/kernel/domain/entity/owner/NativeServerTickFrame";
    private static final String CHILDREN_DESC = "(" + SUPPLIER + ")V";
    private static final String WORLD_LOCALS = SUPPLIER + WORLD_ARRAY + "IIL" + LEVEL + ";J";
    private static final String STAGE = "prts$worldLoop";
    private static final String STAGE_DESC = "(" + WORLD_LOCALS + "L" + THROWABLE + ";)V";
    private static final Handle METAFACTORY = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);

    private PrtsWorldTickLoop() {
    }

    static boolean extract(ClassNode owner) {
        if (!SERVER.equals(owner.name) || owner.methods.stream().anyMatch(method -> STAGE.equals(method.name))) return false;
        for (MethodNode host : owner.methods) {
            if ("tickChildren".equals(host.name) && CHILDREN_DESC.equals(host.desc)) return extract(owner, host);
        }
        return false;
    }

    private static boolean extract(ClassNode owner, MethodNode host) {
        if (host.tryCatchBlocks.size() != 1 || host.visibleLocalVariableAnnotations != null
            || host.invisibleLocalVariableAnnotations != null) return false;
        var handler = host.tryCatchBlocks.getFirst();
        if (!THROWABLE.equals(handler.type)) return false;

        var opcodes = Arrays.stream(host.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0).toList();
        int startIndex = -1;
        MethodInsnNode tick = null;
        for (int i = 0; i < opcodes.size(); i++) {
            if (call(opcodes.get(i), INVOKEVIRTUAL, SERVER, "getWorldArray", "()" + WORLD_ARRAY)) {
                if (startIndex >= 0) return false;
                startIndex = i - 1;
            }
            if (call(opcodes.get(i), INVOKEVIRTUAL, LEVEL, "tick", CHILDREN_DESC)) {
                if (tick != null) return false;
                tick = (MethodInsnNode) opcodes.get(i);
            }
        }
        if (startIndex < 0 || startIndex + 17 >= opcodes.size() || tick == null) return false;
        var setup = opcodes.subList(startIndex, startIndex + 17);
        var start = setup.getFirst();
        if (!worldLocals(setup) || !protectedTick(host, handler, start, tick)) return false;

        for (var insn = host.instructions.getFirst(); insn != start; insn = insn.getNext()) {
            if (insn instanceof FrameNode || insn instanceof JumpInsnNode
                || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) return false;
        }
        int split = host.instructions.indexOf(start);
        for (var insn = start; insn != null; insn = insn.getNext()) {
            if ((insn instanceof JumpInsnNode jump && host.instructions.indexOf(jump.label) < split)
                || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode) return false;
        }
        var firstFrame = firstFrame(start);
        if (firstFrame == null || host.maxLocals < 9 || firstFrameBeforeOpcode(handler.end.getNext()) != null) return false;
        if (firstFrame.type != F_NEW && firstFrame.type != F_FULL
            && (firstFrame.type != F_APPEND || !List.of(WORLD_ARRAY, INTEGER, INTEGER).equals(firstFrame.local))) return false;
        int frameType = firstFrame.type == F_NEW ? F_NEW : F_FULL;

        var stage = new MethodNode(ACC_PRIVATE | ACC_SYNTHETIC, STAGE, STAGE_DESC, null, null);
        var initial = new LabelNode();
        var resume = new LabelNode();
        stage.instructions.add(new VarInsnNode(ALOAD, 2));
        stage.instructions.add(new JumpInsnNode(IFNONNULL, resume));
        stage.instructions.add(initial);
        // The original first frame appends the loop locals to this two-slot baseline.
        stage.instructions.add(frame(frameType, SERVER, SUPPLIER_TYPE));
        for (var insn = start; insn != null; ) {
            var next = insn.getNext();
            host.instructions.remove(insn);
            stage.instructions.add(insn);
            insn = next;
        }
        stage.tryCatchBlocks.add(handler);
        stage.maxLocals = host.maxLocals;
        stage.maxStack = Math.max(host.maxStack, 10);
        insertSuspend(stage, tick, handler.end, resume, frameType);

        host.tryCatchBlocks.clear();
        host.localVariables = null;
        host.instructions.add(new VarInsnNode(ALOAD, 0));
        host.instructions.add(new VarInsnNode(ALOAD, 1));
        // A null saved array starts the original loop. Every resumed array has passed arraylength.
        host.instructions.add(new InsnNode(ACONST_NULL));
        host.instructions.add(new InsnNode(ICONST_0));
        host.instructions.add(new InsnNode(ICONST_0));
        host.instructions.add(new InsnNode(ACONST_NULL));
        host.instructions.add(new InsnNode(LCONST_0));
        host.instructions.add(new InsnNode(ACONST_NULL));
        host.instructions.add(new MethodInsnNode(INVOKESPECIAL, SERVER, STAGE, STAGE_DESC, false));
        host.instructions.add(new InsnNode(RETURN));
        host.maxStack = Math.max(host.maxStack, 9);
        owner.methods.add(stage);
        return true;
    }

    private static boolean worldLocals(List<AbstractInsnNode> setup) {
        return local(setup.get(0), ALOAD, 0) && local(setup.get(2), ASTORE, 2)
            && local(setup.get(3), ALOAD, 2) && setup.get(4).getOpcode() == ARRAYLENGTH && local(setup.get(5), ISTORE, 3)
            && setup.get(6).getOpcode() == ICONST_0 && local(setup.get(7), ISTORE, 4)
            && local(setup.get(8), ILOAD, 4) && local(setup.get(9), ILOAD, 3) && setup.get(10).getOpcode() == IF_ICMPGE
            && local(setup.get(11), ALOAD, 2) && local(setup.get(12), ILOAD, 4) && setup.get(13).getOpcode() == AALOAD
            && local(setup.get(14), ASTORE, 5) && call(setup.get(15), INVOKESTATIC, "net/minecraft/Util", "getNanos", "()J")
            && local(setup.get(16), LSTORE, 6);
    }

    private static FrameNode firstFrame(AbstractInsnNode start) {
        for (var insn = start; insn != null; insn = insn.getNext()) {
            if (insn instanceof FrameNode frame) return frame;
        }
        return null;
    }

    private static FrameNode firstFrameBeforeOpcode(AbstractInsnNode start) {
        for (var insn = start; insn != null && insn.getOpcode() < 0; insn = insn.getNext()) {
            if (insn instanceof FrameNode frame) return frame;
        }
        return null;
    }

    private static boolean protectedTick(MethodNode host, TryCatchBlockNode handler, AbstractInsnNode split, MethodInsnNode tick) {
        var code = host.instructions;
        var level = nextOpcode(handler.start);
        var supplier = nextOpcode(level);
        return code.indexOf(handler.start) > code.indexOf(split) && code.indexOf(handler.end) > code.indexOf(tick)
            && code.indexOf(handler.handler) > code.indexOf(handler.end)
            && local(level, ALOAD, 5) && local(supplier, ALOAD, 1) && nextOpcode(supplier) == tick
            && nextOpcode(tick) == nextOpcode(handler.end) && nextOpcode(tick) instanceof JumpInsnNode post
            && post.getOpcode() == GOTO && code.indexOf(post.label) > code.indexOf(handler.handler);
    }

    private static void insertSuspend(MethodNode stage, MethodInsnNode tick, LabelNode end, LabelNode resume, int frameType) {
        var code = new InsnList();
        for (int slot = 0; slot < 6; slot++) {
            code.add(new VarInsnNode(slot == 3 || slot == 4 ? ILOAD : ALOAD, slot));
        }
        code.add(new VarInsnNode(LLOAD, 6));
        code.add(new InvokeDynamicInsnNode("accept", "(L" + SERVER + ";" + WORLD_LOCALS + ")" + CONSUMER, METAFACTORY,
            Type.getMethodType("(Ljava/lang/Object;)V"), new Handle(H_INVOKESPECIAL, SERVER, STAGE, STAGE_DESC, false),
            Type.getMethodType("(L" + THROWABLE + ";)V")));
        code.add(new MethodInsnNode(INVOKESTATIC, FRAME, "tickWorld", "(L" + LEVEL + ";" + SUPPLIER + CONSUMER + ")Z", false));
        code.add(new JumpInsnNode(IFEQ, end));
        code.add(new InsnNode(RETURN));
        // A resumed failure is thrown from inside the original catch range with the original world still in slot 5.
        code.add(resume);
        code.add(worldFrame(frameType, true));
        code.add(new VarInsnNode(ALOAD, 8));
        code.add(new JumpInsnNode(IFNULL, end));
        code.add(new VarInsnNode(ALOAD, 8));
        code.add(new InsnNode(ATHROW));
        stage.instructions.insertBefore(tick, code);
        stage.instructions.remove(tick);
        stage.instructions.insert(end, worldFrame(frameType, false));
    }

    private static FrameNode worldFrame(int type, boolean resumed) {
        var supplier = "java/util/function/BooleanSupplier";
        return resumed ? frame(type, SERVER, supplier, WORLD_ARRAY, INTEGER, INTEGER, LEVEL, LONG, THROWABLE)
            : frame(type, SERVER, supplier, WORLD_ARRAY, INTEGER, INTEGER, LEVEL, LONG);
    }

    private static FrameNode frame(int type, Object... locals) {
        return new FrameNode(type, locals.length, locals, 0, null);
    }

    private static boolean local(AbstractInsnNode insn, int opcode, int slot) {
        return insn instanceof VarInsnNode local && local.getOpcode() == opcode && local.var == slot;
    }

    private static boolean call(AbstractInsnNode insn, int opcode, String owner, String name, String desc) {
        return insn instanceof MethodInsnNode call && call.getOpcode() == opcode && owner.equals(call.owner)
            && name.equals(call.name) && desc.equals(call.desc);
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode insn) {
        do {
            if (insn == null) return null;
            insn = insn.getNext();
        } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }
}
