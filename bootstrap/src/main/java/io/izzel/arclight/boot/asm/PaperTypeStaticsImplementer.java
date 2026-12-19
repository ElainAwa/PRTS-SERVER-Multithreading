/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

// Writes the remaining paper static methods onto their Bukkit types and forwards each call.
public class PaperTypeStaticsImplementer implements Implementer {

    private static final String HELPER = "io/izzel/arclight/common/paper/PaperTypeStatics";

    private static final Forward[] METHODS = {
        method("org/bukkit/Chunk", "getChunkKey", "(Lorg/bukkit/Location;)J", "chunkKey"),
        method("org/bukkit/Chunk", "getChunkKey", "(II)J", "chunkKey"),
        method("org/bukkit/command/Command", "broadcastCommandMessage",
            "(Lorg/bukkit/command/CommandSender;Lnet/kyori/adventure/text/Component;)V", "commandMessage"),
        method("org/bukkit/command/Command", "broadcastCommandMessage",
            "(Lorg/bukkit/command/CommandSender;Lnet/kyori/adventure/text/Component;Z)V", "commandMessage"),
        method("org/bukkit/inventory/ItemStack", "of", "(Lorg/bukkit/Material;)Lorg/bukkit/inventory/ItemStack;",
            "itemOf"),
        method("org/bukkit/inventory/ItemStack", "of", "(Lorg/bukkit/Material;I)Lorg/bukkit/inventory/ItemStack;",
            "itemOf")
    };

    @Override
    public boolean processClass(ClassNode node) {
        boolean changed = false;
        for (Forward forward : METHODS) {
            if (!forward.owner.equals(node.name)) {
                continue;
            }
            if (hasMethod(node, forward.name, forward.descriptor)) {
                continue;
            }
            node.methods.add(delegate(forward));
            changed = true;
        }
        return changed;
    }

    private static boolean hasMethod(ClassNode node, String name, String descriptor) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode delegate(Forward forward) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, forward.name, forward.descriptor,
            forward.signature, null);
        InsnList code = method.instructions;
        Type[] arguments = Type.getArgumentTypes(forward.descriptor);
        int slot = 0;
        int stack = 0;
        for (Type argument : arguments) {
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
            stack += argument.getSize();
        }
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, forward.helper, forward.descriptor, false));
        Type returned = Type.getReturnType(forward.descriptor);
        code.add(new InsnNode(returned.getOpcode(Opcodes.IRETURN)));
        method.maxStack = Math.max(stack, returned.getSize());
        method.maxLocals = slot;
        return method;
    }

    private static Forward method(String owner, String name, String descriptor, String helper) {
        return new Forward(owner, name, descriptor, null, helper);
    }

    private static Forward signed(String owner, String name, String descriptor, String signature, String helper) {
        return new Forward(owner, name, descriptor, signature, helper);
    }

    private record Forward(String owner, String name, String descriptor, String signature, String helper) {
    }
}
