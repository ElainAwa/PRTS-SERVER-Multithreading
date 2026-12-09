package io.izzel.arclight.boot.asm;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.IdentityHashMap;
import java.util.Map;

/** Extracts the ordered step-up shape computation without moving either world query. */
public final class PrtsMoveCollision implements Implementer {
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String VEC = "Lnet/minecraft/world/phys/Vec3;";
    private static final String BOX = "Lnet/minecraft/world/phys/AABB;";
    private static final String STEP = "prts$clipStepCandidates";
    private static final String STEP_DESC = "(" + VEC + BOX + VEC + BOX + "Ljava/util/List;[F)" + VEC;

    /** Leaves unfamiliar collision implementations in their original form. */
    @Override
    public boolean processClass(ClassNode node) {
        if (!ENTITY.equals(node.name) || node.methods.stream().anyMatch(m -> STEP.equals(m.name))) {
            return false;
        }
        for (MethodNode method : node.methods) {
            if ("collide".equals(method.name) && ("(" + VEC + ")" + VEC).equals(method.desc)) {
                return extract(node, method);
            }
        }
        return false;
    }

    private static boolean extract(ClassNode node, MethodNode host) {
        if (!host.tryCatchBlocks.isEmpty() || host.visibleLocalVariableAnnotations != null
            || host.invisibleLocalVariableAnnotations != null) {
            return false;
        }
        AbstractInsnNode[] code = host.instructions.toArray();
        int from = -1;
        for (int i = 0; i < code.length; i++) {
            if (code[i] instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                && ENTITY.equals(call.owner) && "collectCandidateStepUpHeights".equals(call.name)
                && ("(" + BOX + "Ljava/util/List;FF)[F").equals(call.desc)) {
                if (from != -1) {
                    return false;
                }
                from = i + 1;
            }
        }
        if (from < 0) {
            return false;
        }
        while (from < code.length && code[from].getOpcode() < 0) {
            from++;
        }
        if (from == code.length || !(code[from] instanceof VarInsnNode store)
            || store.getOpcode() != Opcodes.ASTORE || store.var != 13) {
            return false;
        }
        LabelNode fallback = null;
        for (int i = 0; i < from; i++) {
            if (code[i] instanceof JumpInsnNode jump && jump.label.getNext() != null
                && isBaseReturn(jump.label)) {
                fallback = jump.label;
            }
        }
        if (fallback == null || !hasIndependentFrame(fallback)) {
            return false;
        }
        Map<LabelNode, LabelNode> labels = new IdentityHashMap<>();
        int to = from + 1;
        while (to < code.length && code[to] != fallback) {
            if (code[to] instanceof LabelNode label) {
                labels.put(label, new LabelNode());
            }
            to++;
        }
        if (to == code.length) {
            return false;
        }
        labels.put(fallback, new LabelNode());
        for (int i = 0; i < from; i++) {
            if (code[i] instanceof JumpInsnNode jump && jump.label != fallback && labels.containsKey(jump.label)) {
                return false;
            }
        }
        // The original loop consumes the step box, its ordered shapes and the candidate array.
        MethodNode step = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
            STEP, STEP_DESC, null, null);
        for (int i = from + 1; i < to; i++) {
            AbstractInsnNode insn = code[i];
            if (insn instanceof FrameNode || insn instanceof LineNumberNode) {
                continue;
            }
            if (!isGeometry(insn, labels)) {
                return false;
            }
            AbstractInsnNode copy = insn.clone(labels);
            if (copy instanceof VarInsnNode var) {
                var.var = switch (var.var) {
                    case 1 -> 0;
                    case 2 -> 1;
                    case 4 -> 2;
                    case 9 -> 3;
                    case 11 -> 4;
                    default -> var.var >= 13 ? var.var - 8 : -1;
                };
                if (var.var < 0) {
                    return false;
                }
            } else if (copy instanceof IincInsnNode increment) {
                if (increment.var < 14) {
                    return false;
                }
                increment.var -= 8;
            }
            step.instructions.add(copy);
        }
        step.instructions.add(labels.get(fallback));
        step.instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
        step.instructions.add(new InsnNode(Opcodes.ARETURN));
        MethodNode framed;
        try {
            framed = withFrames(node, step);
        } catch (IllegalArgumentException | IllegalStateException unsupported) {
            return false;
        }

        InsnList resume = new InsnList();
        for (int slot : new int[]{1, 2, 4, 9, 11, 13}) {
            resume.add(new VarInsnNode(Opcodes.ALOAD, slot));
        }
        resume.add(new MethodInsnNode(Opcodes.INVOKESTATIC, ENTITY, STEP, STEP_DESC, false));
        resume.add(new InsnNode(Opcodes.ARETURN));
        host.instructions.insert(store, resume);
        for (int i = from + 1; i < to; i++) {
            host.instructions.remove(code[i]);
        }
        if (host.localVariables != null) {
            host.localVariables.removeIf(v -> !host.instructions.contains(v.start) || !host.instructions.contains(v.end));
        }
        host.maxStack = Math.max(host.maxStack, 6);
        node.methods.add(framed);
        return true;
    }

    private static boolean hasIndependentFrame(LabelNode label) {
        // The base return cannot inherit locals from a frame that moves into the helper.
        for (AbstractInsnNode insn = label.getNext(); insn != null && insn.getOpcode() < 0; insn = insn.getNext()) {
            if (insn instanceof FrameNode frame) {
                return frame.type == Opcodes.F_FULL || frame.type == Opcodes.F_NEW;
            }
        }
        return false;
    }

    private static boolean isBaseReturn(LabelNode label) {
        AbstractInsnNode next = nextOpcode(label);
        return next instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 4
            && nextOpcode(load) != null && nextOpcode(load).getOpcode() == Opcodes.ARETURN;
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode insn) {
        do {
            insn = insn.getNext();
        } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }

    private static boolean isGeometry(AbstractInsnNode insn, Map<LabelNode, LabelNode> labels) {
        if (insn instanceof JumpInsnNode jump) {
            return labels.containsKey(jump.label);
        }
        if (insn instanceof MethodInsnNode call) {
            return switch (call.owner) {
                case ENTITY -> call.getOpcode() == Opcodes.INVOKESTATIC && "collideWithShapes".equals(call.name)
                    && ("(" + VEC + BOX + "Ljava/util/List;)" + VEC).equals(call.desc);
                case "net/minecraft/world/phys/Vec3" -> "<init>".equals(call.name)
                    || "horizontalDistanceSqr".equals(call.name) || "add".equals(call.name);
                default -> false;
            };
        }
        if (insn instanceof FieldInsnNode field) {
            return field.getOpcode() == Opcodes.GETFIELD && "D".equals(field.desc)
                && (("net/minecraft/world/phys/Vec3".equals(field.owner) && ("x".equals(field.name) || "z".equals(field.name)))
                    || ("net/minecraft/world/phys/AABB".equals(field.owner) && "minY".equals(field.name)));
        }
        return !(insn instanceof InvokeDynamicInsnNode || insn instanceof TableSwitchInsnNode
            || insn instanceof LookupSwitchInsnNode || insn instanceof MultiANewArrayInsnNode);
    }

    private static MethodNode withFrames(ClassNode owner, MethodNode method) {
        // Compute frames for the extracted static method without loading game classes in bootstrap.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String left, String right) {
                throw new IllegalStateException("Unexpected reference merge in collision geometry");
            }
        };
        writer.visit(owner.version, owner.access, owner.name, null, owner.superName, null);
        method.accept(writer);
        writer.visitEnd();
        ClassNode framed = new ClassNode();
        new ClassReader(writer.toByteArray()).accept(framed, 0);
        return framed.methods.getFirst();
    }
}
