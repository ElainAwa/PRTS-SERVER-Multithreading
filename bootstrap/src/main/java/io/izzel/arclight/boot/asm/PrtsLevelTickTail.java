package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Label;
import org.objectweb.asm.tree.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;

/** Exposes the original level and server tick suffixes to the root continuation. */
public final class PrtsLevelTickTail implements Implementer {
    private static final String SERVER = "net/minecraft/server/MinecraftServer";
    private static final String DEDICATED = "net/minecraft/server/dedicated/DedicatedServer";
    private static final String LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String PROFILER = "net/minecraft/util/profiling/ProfilerFiller";
    private static final String SUPPLIER_TYPE = "java/util/function/BooleanSupplier";
    private static final String SUPPLIER = "L" + SUPPLIER_TYPE + ";";
    private static final String FRAME = "io/izzel/arclight/common/prts/kernel/domain/entity/owner/NativeServerTickFrame";
    private static final String TICK_DESC = "(" + SUPPLIER + ")V";
    private static final String LEVEL_TAIL = "prts$levelAfterEntities";
    private static final String LEVEL_DESC = "(L" + PROFILER + ";" + SUPPLIER + "Z)V";
    private static final String DEDICATED_TAIL = "prts$dedicatedAfterChildren";
    private static final String SERVER_TAIL = "prts$serverAfterChildren";
    private static final String SERVER_DESC = "(" + SUPPLIER + "J)V";
    private static final String RUN_TAIL = "prts$afterRunTick";
    private static final String RUN_DESC = "(JZ)V";
    private static final int STAGE_ACCESS = ACC_PUBLIC | ACC_FINAL | ACC_SYNTHETIC;

    /** Rewrites only a host with the required original calls, control flow and stage entries. */
    @Override
    public boolean processClass(ClassNode node) {
        return switch (node.name) {
            case SERVER -> extractServer(node);
            case DEDICATED -> extractDedicated(node);
            case LEVEL -> extractLevel(node);
            default -> false;
        };
    }

    private static boolean extractServer(ClassNode node) {
        if (hasStage(node, "ServerStages", SERVER_TAIL, RUN_TAIL, "prts$worldLoop")) return false;
        MethodNode children = method(node, "tickChildren", TICK_DESC);
        MethodNode tick = method(node, "tickServer", TICK_DESC);
        MethodNode run = method(node, "runServer", "()V");
        if (children == null || tick == null || run == null) return false;
        // Stage the three edits together. The root must not run without the world loop and both suffixes.
        var prepared = new ClassNode();
        prepared.name = node.name;
        prepared.methods.add(copy(children));
        prepared.methods.add(copy(tick));
        prepared.methods.add(copy(run));
        if (!PrtsWorldTickLoop.extract(prepared) || !extractServerTick(prepared, prepared.methods.get(1))
            || !extractRunTick(prepared, prepared.methods.get(2))) return false;
        node.methods.set(node.methods.indexOf(children), prepared.methods.get(0));
        node.methods.set(node.methods.indexOf(tick), prepared.methods.get(1));
        node.methods.set(node.methods.indexOf(run), prepared.methods.get(2));
        node.methods.addAll(prepared.methods.subList(3, prepared.methods.size()));
        node.interfaces.add(FRAME + "$ServerStages");
        return true;
    }

    private static MethodNode copy(MethodNode original) {
        var copy = new MethodNode(ASM9, original.access, original.name, original.desc, original.signature, original.exceptions.toArray(String[]::new)) {
            private final IdentityHashMap<Label, LabelNode> labels = new IdentityHashMap<>();

            @Override
            protected LabelNode getLabelNode(Label label) {
                return labels.computeIfAbsent(label, ignored -> new LabelNode());
            }
        };
        original.accept(copy);
        return copy;
    }

    private static boolean extractDedicated(ClassNode owner) {
        if (!SERVER.equals(owner.superName) || hasStage(owner, "DedicatedStages", DEDICATED_TAIL)) return false;
        var host = method(owner, "tickChildren", TICK_DESC);
        if (host == null || !host.tryCatchBlocks.isEmpty()) return false;
        var code = Arrays.stream(host.instructions.toArray()).filter(insn -> insn.getOpcode() >= 0).toList();
        if (code.size() != 6 || !local(code.get(0), ALOAD, 0) || !local(code.get(1), ALOAD, 1)
            || !call(code.get(2), INVOKESPECIAL, SERVER, "tickChildren", TICK_DESC) || !local(code.get(3), ALOAD, 0)
            || !call(code.get(4), INVOKEVIRTUAL, DEDICATED, "handleConsoleInputs", "()V") || code.get(5).getOpcode() != RETURN) return false;
        var stage = new MethodNode(STAGE_ACCESS, DEDICATED_TAIL, "()V", null, null);
        for (var insn : code.subList(3, 6)) stage.instructions.add(insn.clone(null));
        stage.maxStack = 1;
        stage.maxLocals = 1;
        replaceTail(host, code.get(2), wrappedTail(DEDICATED, "dedicatedAfterChildren", TICK_DESC, true, new VarInsnNode(ALOAD, 1)));
        host.maxStack = Math.max(2, host.maxStack);
        owner.methods.add(stage);
        owner.interfaces.add(FRAME + "$DedicatedStages");
        return true;
    }

    private static boolean extractRunTick(ClassNode owner, MethodNode host) {
        var anchor = anchor(host, INVOKEVIRTUAL, SERVER, "tickServer", TICK_DESC);
        var stageLocals = List.of(SERVER, LONG, INTEGER);
        if (anchor == null || !runAnchorFrame(anchor, stageLocals)) return false;
        var labels = new IdentityHashMap<LabelNode, LabelNode>();
        JumpInsnNode back = null;
        for (var insn = anchor.getNext(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LabelNode label) labels.put(label, new LabelNode());
            if (insn instanceof JumpInsnNode jump && jump.getOpcode() == GOTO && !labels.containsKey(jump.label)) {
                back = jump;
                break;
            }
        }
        if (back == null) return false;
        var header = nextOpcode(back.label);
        var readRunning = nextOpcode(header);
        if (!local(header, ALOAD, 0) || !(readRunning instanceof FieldInsnNode running)
            || running.getOpcode() != GETFIELD || !SERVER.equals(running.owner) || !"running".equals(running.name)
            || !"Z".equals(running.desc) || !(nextOpcode(running) instanceof JumpInsnNode exit) || exit.getOpcode() != IFEQ
            || host.instructions.indexOf(exit.label) <= host.instructions.indexOf(back)
            || host.instructions.indexOf(header) >= host.instructions.indexOf(anchor)
            || !insideRunHandlers(host, header, back)) return false;
        for (var handler : host.tryCatchBlocks) {
            if (labels.containsKey(handler.start) || labels.containsKey(handler.end) || labels.containsKey(handler.handler)) return false;
        }
        if (!noIncomingBranches(host, anchor.getNext(), back, labels)) return false;
        var stage = new MethodNode(STAGE_ACCESS, RUN_TAIL, RUN_DESC, null, null);
        for (var insn = anchor.getNext(); insn != back; insn = insn.getNext()) {
            if (!insideBranch(insn, labels) || insn instanceof IincInsnNode
                || (insn instanceof VarInsnNode local && !local(local, ALOAD, 0) && !local(local, LLOAD, 1) && !local(local, ILOAD, 3))) return false;
            if (insn instanceof FrameNode frame) {
                if (frame.type == F_NEW && frame.local.size() >= 3 && frame.local.subList(0, 3).equals(stageLocals) && frame.stack.isEmpty()) {
                    stage.instructions.add(new FrameNode(F_NEW, 3, stageLocals.toArray(), 0, null));
                } else if (frame.type == F_SAME) {
                    stage.instructions.add(frame.clone(labels));
                } else return false;
            } else if (!(insn instanceof LineNumberNode)) stage.instructions.add(insn.clone(labels));
        }
        stage.instructions.add(new InsnNode(RETURN));
        stage.maxStack = host.maxStack;
        stage.maxLocals = 4;

        // Reuse the original framed loop header inside the crash and shutdown handlers.
        var service = new InsnList();
        service.add(new VarInsnNode(ALOAD, 0));
        service.add(wrapper(SERVER, "serviceRoot", "()Z"));
        service.add(new JumpInsnNode(IFNE, back.label));
        host.instructions.insertBefore(header, service);
        for (var insn = anchor.getNext(); insn != back; ) {
            var next = insn.getNext();
            host.instructions.remove(insn);
            insn = next;
        }
        var finish = wrappedTail(SERVER, "afterRunTick", RUN_DESC, false, new VarInsnNode(LLOAD, 1), new VarInsnNode(ILOAD, 3));
        host.instructions.insert(anchor, finish);
        host.instructions.set(anchor, wrapper(SERVER, "tickRoot", TICK_DESC));
        host.maxStack = Math.max(4, host.maxStack);
        host.localVariables = null;
        owner.methods.add(stage);
        return true;
    }

    private static boolean runAnchorFrame(MethodInsnNode anchor, List<?> stageLocals) {
        for (var insn = anchor.getPrevious(); insn != null && insn.getOpcode() < 0; insn = insn.getPrevious()) {
            if (insn instanceof FrameNode frame) {
                return (frame.type == F_FULL || frame.type == F_NEW) && frame.local.size() >= stageLocals.size()
                    && frame.local.subList(0, stageLocals.size()).equals(stageLocals)
                    && List.of(SERVER, SUPPLIER_TYPE).equals(frame.stack);
            }
        }
        return false;
    }

    private static boolean insideRunHandlers(MethodNode host, AbstractInsnNode header, AbstractInsnNode back) {
        int start = host.instructions.indexOf(header);
        int end = host.instructions.indexOf(back);
        boolean crash = false;
        boolean shutdown = false;
        for (var handler : host.tryCatchBlocks) {
            if (host.instructions.indexOf(handler.start) <= start && end < host.instructions.indexOf(handler.end)) {
                crash |= "java/lang/Throwable".equals(handler.type);
                shutdown |= handler.type == null;
            }
        }
        return crash && shutdown;
    }

    private static boolean extractServerTick(ClassNode owner, MethodNode host) {
        if (!host.tryCatchBlocks.isEmpty()) return false;
        var anchor = anchor(host, INVOKEVIRTUAL, SERVER, "tickChildren", TICK_DESC);
        if (anchor == null || !local(previousOpcode(anchor), ALOAD, 1)
            || !local(previousOpcode(previousOpcode(anchor)), ALOAD, 0)) return false;
        var labels = new IdentityHashMap<LabelNode, LabelNode>();
        for (var insn = anchor.getNext(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LabelNode label) labels.put(label, new LabelNode());
        }
        if (!noIncomingBranches(host, anchor.getNext(), null, labels)) return false;
        boolean tickStart = false;
        for (var insn = host.instructions.getFirst(); insn != anchor; insn = insn.getNext()) {
            if (insn instanceof FrameNode || insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode
                || insn instanceof LookupSwitchInsnNode || insn.getOpcode() == RETURN || insn.getOpcode() == ATHROW) return false;
            if (local(insn, LSTORE, 2)) {
                if (tickStart || !call(previousOpcode(insn), INVOKESTATIC, "net/minecraft/Util", "getNanos", "()J")) return false;
                tickStart = true;
            }
        }
        if (!tickStart) return false;
        var stage = new MethodNode(STAGE_ACCESS, SERVER_TAIL, SERVER_DESC, null, null);
        boolean firstFrame = true;
        var stageLocals = List.of(SERVER, SUPPLIER_TYPE, LONG);
        for (var insn = anchor.getNext(); insn != null; insn = insn.getNext()) {
            if (!insideBranch(insn, labels)) return false;
            if (insn instanceof FrameNode frame && firstFrame) {
                // Slot 2 is a new local in the host and an incoming argument in the suffix.
                if (frame.type == F_APPEND && List.of(LONG).equals(frame.local)) {
                    stage.instructions.add(new FrameNode(F_SAME, 0, null, 0, null));
                } else if ((frame.type == F_NEW || frame.type == F_FULL) && stageLocals.equals(frame.local) && frame.stack.isEmpty()) {
                    stage.instructions.add(frame.clone(labels));
                } else return false;
                firstFrame = false;
            } else if (!(insn instanceof LineNumberNode)) stage.instructions.add(insn.clone(labels));
        }
        if (firstFrame) return false;
        stage.maxStack = host.maxStack;
        stage.maxLocals = host.maxLocals;
        replaceTail(host, anchor, wrappedTail(SERVER, "serverAfterChildren", SERVER_DESC, true, new VarInsnNode(ALOAD, 1), new VarInsnNode(LLOAD, 2)));
        host.maxStack = Math.max(4, host.maxStack);
        owner.methods.add(stage);
        return true;
    }

    private static boolean extractLevel(ClassNode owner) {
        if (hasStage(owner, "LevelStages", LEVEL_TAIL)) return false;
        var host = method(owner, "tick", TICK_DESC);
        if (host == null || !host.tryCatchBlocks.isEmpty()) return false;
        var blockTick = anchor(host, INVOKEVIRTUAL, LEVEL, "tickBlockEntities", "()V");
        var receiver = previousOpcode(blockTick);
        var pop = previousOpcode(receiver);
        var start = previousOpcode(pop);
        if (!local(receiver, ALOAD, 0) || !call(pop, INVOKEINTERFACE, PROFILER, "pop", "()V") || !local(start, ALOAD, 2)) return false;
        if (!(blockTick.getNext() instanceof LabelNode bypass)) return false;
        var movedLabels = new IdentityHashMap<LabelNode, LabelNode>();
        int incoming = 0;
        FrameNode bypassFrame = null;
        boolean returned = false;
        for (var insn = start; insn != null; insn = insn.getNext()) {
            if (insn instanceof LabelNode label && label != bypass) movedLabels.put(label, new LabelNode());
            if (insn instanceof FrameNode frame) {
                if (bypassFrame != null || frame.stack != null && !frame.stack.isEmpty() || nextOpcode(bypass) != nextOpcode(frame)) return false;
                bypassFrame = frame;
            }
            if (insn.getOpcode() < 0) continue;
            if (returned || insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode
                || insn instanceof IincInsnNode || (insn instanceof VarInsnNode load && (load.getOpcode() != ALOAD || load.var > 2))) return false;
            returned = insn.getOpcode() == RETURN;
        }
        if (!returned || bypassFrame == null || !noIncomingBranches(host, start, null, movedLabels)) return false;
        for (var insn = host.instructions.getFirst(); insn != start; insn = insn.getNext()) {
            if (insn instanceof JumpInsnNode jump && jump.label == bypass) incoming++;
        }
        if (incoming != 1) return false;
        // The bypass shares the common suffix, but skips the entity profiler pop and block ticks.
        var stage = new MethodNode(STAGE_ACCESS, LEVEL_TAIL, LEVEL_DESC, null, null);
        var common = new LabelNode();
        stage.instructions.add(new VarInsnNode(ILOAD, 3));
        stage.instructions.add(new JumpInsnNode(IFEQ, common));
        for (var insn = start; insn != null; insn = insn.getNext()) {
            if (insn == bypass) {
                stage.instructions.add(common);
                if (bypassFrame.type == F_NEW) {
                    stage.instructions.add(new FrameNode(F_NEW, 4, new Object[]{LEVEL, PROFILER, SUPPLIER_TYPE, INTEGER}, 0, null));
                } else stage.instructions.add(new FrameNode(F_SAME, 0, null, 0, null));
            }
            if (insn.getOpcode() < 0) continue;
            var clone = insn.clone(null);
            if (clone instanceof VarInsnNode load && load.var != 0) load.var = 3 - load.var;
            stage.instructions.add(clone);
        }
        stage.maxStack = host.maxStack;
        stage.maxLocals = 4;
        host.instructions.insertBefore(start, levelTail(true));
        for (var insn = start; insn != null; ) {
            var next = insn.getNext();
            if (insn != bypass && insn != bypassFrame) host.instructions.remove(insn);
            insn = next;
        }
        host.instructions.add(levelTail(false));
        host.localVariables = null;
        host.maxStack = Math.max(4, host.maxStack);
        owner.methods.add(stage);
        owner.interfaces.add(FRAME + "$LevelStages");
        return true;
    }

    private static MethodNode method(ClassNode owner, String name, String desc) {
        for (var method : owner.methods) {
            if (name.equals(method.name) && desc.equals(method.desc) && (method.access & ACC_STATIC) == 0
                && method.visibleLocalVariableAnnotations == null && method.invisibleLocalVariableAnnotations == null) return method;
        }
        return null;
    }

    private static boolean hasStage(ClassNode owner, String bridge, String... names) {
        return owner.interfaces.contains(FRAME + "$" + bridge)
            || owner.methods.stream().anyMatch(method -> Arrays.asList(names).contains(method.name));
    }

    private static MethodInsnNode anchor(MethodNode host, int opcode, String owner, String name, String desc) {
        MethodInsnNode anchor = null;
        for (var insn : host.instructions) {
            if (call(insn, opcode, owner, name, desc)) {
                if (anchor != null) return null;
                anchor = (MethodInsnNode) insn;
            }
        }
        return anchor;
    }

    private static boolean insideBranch(AbstractInsnNode insn, IdentityHashMap<LabelNode, LabelNode> labels) {
        return !(insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode)
            && (!(insn instanceof JumpInsnNode jump) || labels.containsKey(jump.label));
    }

    private static boolean noIncomingBranches(MethodNode host, AbstractInsnNode start, AbstractInsnNode end, IdentityHashMap<LabelNode, LabelNode> labels) {
        for (var insn = host.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn == start) {
                if (end == null) break;
                insn = end;
            }
            if (insn instanceof JumpInsnNode jump && labels.containsKey(jump.label)
                || insn instanceof TableSwitchInsnNode table && (labels.containsKey(table.dflt) || table.labels.stream().anyMatch(labels::containsKey))
                || insn instanceof LookupSwitchInsnNode lookup && (labels.containsKey(lookup.dflt) || lookup.labels.stream().anyMatch(labels::containsKey))) return false;
        }
        return true;
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode insn) {
        do {
            if (insn == null) return null;
            insn = insn.getPrevious();
        } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode insn) {
        do {
            if (insn == null) return null;
            insn = insn.getNext();
        } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }

    private static boolean local(AbstractInsnNode insn, int opcode, int slot) {
        return insn instanceof VarInsnNode load && load.getOpcode() == opcode && load.var == slot;
    }

    private static boolean call(AbstractInsnNode insn, int opcode, String owner, String name, String desc) {
        return insn instanceof MethodInsnNode call && call.getOpcode() == opcode && owner.equals(call.owner)
            && name.equals(call.name) && desc.equals(call.desc);
    }

    private static void replaceTail(MethodNode host, AbstractInsnNode anchor, InsnList replacement) {
        while (anchor.getNext() != null) host.instructions.remove(anchor.getNext());
        host.instructions.add(replacement);
        host.localVariables = null;
    }

    private static InsnList levelTail(boolean afterEntities) {
        return wrappedTail(LEVEL, "afterEntities", LEVEL_DESC, true,
            new VarInsnNode(ALOAD, 2), new VarInsnNode(ALOAD, 1), new InsnNode(afterEntities ? ICONST_1 : ICONST_0));
    }

    private static InsnList wrappedTail(String host, String name, String desc, boolean returns, AbstractInsnNode... arguments) {
        var code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 0));
        for (var argument : arguments) code.add(argument);
        code.add(wrapper(host, name, desc));
        if (returns) code.add(new InsnNode(RETURN));
        return code;
    }

    private static MethodInsnNode wrapper(String host, String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, FRAME, name, "(L" + host + ";" + desc.substring(1), false);
    }
}
