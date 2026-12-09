package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

/** Keeps subclass successors after their suspended superclass update without duplicating native code. */
public final class PrtsInheritedTickTails implements Implementer {
    private static final String PROGRAM =
        "io/izzel/arclight/common/prts/kernel/domain/entity/owner/InheritedTickProgram";

    @Override
    public boolean processClass(ClassNode node) {
        String method;
        String parent;
        String stage;
        String contract;
        switch (node.name) {
            case "net/minecraft/world/entity/AgeableMob" -> {
                method = "aiStep";
                parent = "net/minecraft/world/entity/PathfinderMob";
                stage = "prts$ageStepTail";
                contract = "AgeStage";
            }
            case "net/minecraft/world/entity/animal/Animal" -> {
                method = "aiStep";
                parent = "net/minecraft/world/entity/AgeableMob";
                stage = "prts$animalStepTail";
                contract = "AnimalStage";
            }
            case "net/minecraft/world/entity/npc/Villager" -> {
                method = "tick";
                parent = "net/minecraft/world/entity/npc/AbstractVillager";
                stage = "prts$villagerTickTail";
                contract = "VillagerStage";
            }
            default -> {
                return false;
            }
        }
        return TailRegionExtractor.extractProgram(node, method, "()V",
            call -> call.getOpcode() == Opcodes.INVOKESPECIAL && parent.equals(call.owner)
                && method.equals(call.name) && "()V".equals(call.desc),
            stage, PROGRAM + "$" + contract, PROGRAM);
    }
}
