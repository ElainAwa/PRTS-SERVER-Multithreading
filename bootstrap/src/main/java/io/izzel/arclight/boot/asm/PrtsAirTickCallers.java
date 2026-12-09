package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Propagates a suspended air position through the synchronous tick callers and moves each layer's
 * post-super region out so the owner driver resumes it without re-entering the caller (the injected
 * HEAD observers and any cancel semantics would otherwise run a second time). Every guard sits
 * exactly after the superclass tick call; without a bound position it never returns early, so the
 * default path is unchanged. The Villager chain is exactly {@code LivingEntity.baseTick ->
 * Entity.tick -> LivingEntity.tick -> Mob.tick -> Villager.tick}; the mob and villager tails are
 * already extracted by their own transforms, so only the entity and living regions move here.
 */
public final class PrtsAirTickCallers implements Implementer {

    private static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String MOB = "net/minecraft/world/entity/Mob";
    private static final String VILLAGER = "net/minecraft/world/entity/npc/Villager";
    private static final String ABSTRACT_VILLAGER =
        "net/minecraft/world/entity/npc/AbstractVillager";
    private static final String PROGRAM =
        "io/izzel/arclight/common/prts/kernel/domain/entity/owner/NativeAirContinuation";
    private static final String ENTITY_STAGE_IFACE = PROGRAM + "$EntityTickStage";
    private static final String LIVING_STAGE_IFACE = PROGRAM + "$LivingTickStage";
    private static final String ENTITY_STAGE = "prts$entityTickAfterBaseTick";
    private static final String LIVING_STAGE = "prts$livingTickAfterSuper";

    @Override
    public boolean processClass(ClassNode node) {
        return switch (node.name) {
            case ENTITY -> entity(node);
            case LIVING -> living(node);
            case MOB -> guard(node, LIVING);
            case VILLAGER -> guard(node, ABSTRACT_VILLAGER);
            default -> false;
        };
    }

    /** Moves {@code Entity.tick}'s post-base-tick region (including later observers) out. */
    private static boolean entity(ClassNode node) {
        MethodNode host = PrtsAirBaseTick.method(node, "tick", "()V");
        if (host == null) {
            return false;
        }
        MethodInsnNode baseTick = findCall(host, Opcodes.INVOKEVIRTUAL, "baseTick", null);
        if (baseTick == null) {
            return false;
        }
        if (!extractAndPublish(node, "baseTick", ENTITY_STAGE, ENTITY_STAGE_IFACE)) {
            return false;
        }
        insertGuard(host, baseTick);
        return true;
    }

    /** Moves {@code LivingEntity.tick}'s post-{@code Entity.tick} region out. */
    private static boolean living(ClassNode node) {
        MethodNode host = PrtsAirBaseTick.method(node, "tick", "()V");
        if (host == null) {
            return false;
        }
        MethodInsnNode superCall = findCall(host, Opcodes.INVOKESPECIAL, "tick", ENTITY);
        if (superCall == null) {
            return false;
        }
        if (!extractAndPublish(node, "tick", LIVING_STAGE, LIVING_STAGE_IFACE)) {
            return false;
        }
        insertGuard(host, superCall);
        return true;
    }

    /** Adds the suspension guard to a layer whose post-super region another transform already moved. */
    private static boolean guard(ClassNode node, String superOwner) {
        MethodNode host = PrtsAirBaseTick.method(node, "tick", "()V");
        if (host == null) {
            return false;
        }
        MethodInsnNode superCall = findCall(host, Opcodes.INVOKESPECIAL, "tick", superOwner);
        if (superCall == null || alreadyGuarded(host)) {
            return false;
        }
        insertGuard(host, superCall);
        return true;
    }

    /**
     * Extracts the region after the anchored region call in {@code tick} and publishes it as
     * {@code stage}. Refuses when the extractor cannot move the region or the produced descriptor is
     * not the single-entry {@code ()V}; the host then keeps its original path instead of claiming an
     * interface it cannot implement.
     */
    private static boolean extractAndPublish(ClassNode node, String callName, String stageName,
                                             String interfaceName) {
        if (PrtsAirBaseTick.method(node, stageName, null) != null) {
            return false;
        }
        boolean extracted = TailRegionExtractor.extract(node, "tick", "()V",
            call -> callName.equals(call.name) && "()V".equals(call.desc)
                && (callName.equals("baseTick")
                    ? call.getOpcode() == Opcodes.INVOKEVIRTUAL
                    : call.getOpcode() == Opcodes.INVOKESPECIAL),
            stageName);
        if (!extracted) {
            return false;
        }
        MethodNode stage = PrtsAirBaseTick.method(node, stageName, null);
        if (stage == null || !"()V".equals(stage.desc)) {
            return false;
        }
        PrtsAirBaseTick.stripPrologue(stage);
        stage.access = (stage.access & ~Opcodes.ACC_PRIVATE) | Opcodes.ACC_PUBLIC;
        if (!node.interfaces.contains(interfaceName)) {
            node.interfaces.add(interfaceName);
        }
        return true;
    }

    private static void insertGuard(MethodNode host, MethodInsnNode superCall) {
        LabelNode runPost = new LabelNode();
        InsnList guard = new InsnList();
        guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
        guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PROGRAM, "suspended",
            "(Lnet/minecraft/world/entity/Entity;)Z", false));
        guard.add(new JumpInsnNode(Opcodes.IFEQ, runPost));
        guard.add(new InsnNode(Opcodes.RETURN));
        guard.add(runPost);
        host.instructions.insert(superCall, guard);
        host.maxStack = host.maxStack + 1;
    }

    private static MethodInsnNode findCall(MethodNode host, int opcode, String name, String owner) {
        for (AbstractInsnNode cursor = host.instructions.getFirst(); cursor != null;
             cursor = cursor.getNext()) {
            if (cursor instanceof MethodInsnNode call && call.getOpcode() == opcode
                && name.equals(call.name) && "()V".equals(call.desc)
                && (owner == null || owner.equals(call.owner))) {
                return call;
            }
        }
        return null;
    }

    private static boolean alreadyGuarded(MethodNode host) {
        for (AbstractInsnNode cursor = host.instructions.getFirst(); cursor != null;
             cursor = cursor.getNext()) {
            if (cursor instanceof MethodInsnNode call
                && call.getOpcode() == Opcodes.INVOKESTATIC && PROGRAM.equals(call.owner)
                && "suspended".equals(call.name)) {
                return true;
            }
        }
        return false;
    }
}
