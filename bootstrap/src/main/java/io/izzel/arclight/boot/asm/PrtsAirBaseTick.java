package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Splits {@code LivingEntity.baseTick} at its single {@code CommonHooks.onLivingBreathe} call. The
 * original suffix after the call moves verbatim into {@code prts$baseTickAirSuffix}; the host entry
 * routes the air call through the resumable program. Without a bound position the program runs the
 * original host call inline and returns false, so the default path is unchanged; with one it saves
 * the two operand values and the host returns without the suffix, which a later owner pass resumes.
 * No air branch is rewritten and no counter is instrumented.
 */
public final class PrtsAirBaseTick implements Implementer {

    private static final String OWNER = "net/minecraft/world/entity/LivingEntity";
    private static final String HOST = "baseTick";
    private static final String HOST_DESC = "()V";
    private static final String STAGE = "prts$baseTickAirSuffix";
    private static final String HOOK = "net/neoforged/neoforge/common/CommonHooks";
    private static final String HOOK_DESC = "(Lnet/minecraft/world/entity/LivingEntity;II)V";
    private static final String PROGRAM =
        "io/izzel/arclight/common/prts/kernel/domain/entity/owner/NativeAirContinuation";
    private static final String STAGES =
        "io/izzel/arclight/common/prts/kernel/domain/entity/owner/NativeAirContinuation$BaseTickStage";

    @Override
    public boolean processClass(ClassNode node) {
        if (!OWNER.equals(node.name)) {
            return false;
        }
        if (method(node, STAGE, null) != null) {
            return false;
        }
        boolean extracted = TailRegionExtractor.extract(node, HOST, HOST_DESC,
            PrtsAirBaseTick::isBreathe, STAGE);
        if (!extracted) {
            return false;
        }
        MethodNode stage = method(node, STAGE, null);
        MethodNode host = method(node, HOST, HOST_DESC);
        if (stage == null || host == null) {
            return false;
        }
        stripPrologue(stage);
        stage.access = (stage.access & ~Opcodes.ACC_PRIVATE) | Opcodes.ACC_PUBLIC;
        // The interface declares the multi-entry (I)V form; a different shape keeps the host path.
        if ("(I)V".equals(stage.desc) && !node.interfaces.contains(STAGES)) {
            node.interfaces.add(STAGES);
        }
        AbstractInsnNode anchor = findBreathe(host);
        if (anchor == null) {
            return false;
        }
        MethodInsnNode breathe = new MethodInsnNode(Opcodes.INVOKESTATIC, PROGRAM, "breathe",
            "(L" + OWNER + ";II)Z", false);
        host.instructions.set(anchor, breathe);
        LabelNode runSuffix = new LabelNode();
        InsnList branch = new InsnList();
        branch.add(new JumpInsnNode(Opcodes.IFEQ, runSuffix));
        branch.add(new InsnNode(Opcodes.RETURN));
        branch.add(runSuffix);
        host.instructions.insert(breathe, branch);
        // breathe pushes a boolean the original void call did not.
        host.maxStack = host.maxStack + 1;
        return true;
    }

    private static boolean isBreathe(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKESTATIC && HOOK.equals(call.owner)
            && "onLivingBreathe".equals(call.name) && HOOK_DESC.equals(call.desc);
    }

    private static AbstractInsnNode findBreathe(MethodNode host) {
        for (AbstractInsnNode cursor = host.instructions.getFirst(); cursor != null;
             cursor = cursor.getNext()) {
            if (cursor instanceof MethodInsnNode call && isBreathe(call)) {
                return cursor;
            }
        }
        return null;
    }

    /** The extractor's prologue writes a StageCounters key; a moved suffix adds no new counter. */
    static void stripPrologue(MethodNode stage) {
        AbstractInsnNode first = stage.instructions.getFirst();
        if (!(first instanceof LdcInsnNode)) {
            return;
        }
        AbstractInsnNode second = first.getNext();
        if (second instanceof MethodInsnNode call && call.owner.endsWith("StageCounters")
            && "note".equals(call.name)) {
            stage.instructions.remove(first);
            stage.instructions.remove(second);
        }
    }

    static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && (desc == null || desc.equals(method.desc))) {
                return method;
            }
        }
        return null;
    }
}
