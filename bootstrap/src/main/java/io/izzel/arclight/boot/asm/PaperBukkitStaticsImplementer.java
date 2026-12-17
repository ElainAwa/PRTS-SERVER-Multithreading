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

// Writes paper's extra static methods onto Bukkit and forwards each call unchanged.
public class PaperBukkitStaticsImplementer implements Implementer {

    private static final String BUKKIT = "org/bukkit/Bukkit";
    private static final String HELPER = "io/izzel/arclight/common/paper/PaperBukkitStatics";

    private static final Forward[] METHODS = {
        method("getMinecraftVersion", "()Ljava/lang/String;"),
        method("getWorld", "(Lorg/bukkit/NamespacedKey;)Lorg/bukkit/World;"),
        method("getWorld", "(Lnet/kyori/adventure/key/Key;)Lorg/bukkit/World;"),
        method("broadcast", "(Lnet/kyori/adventure/text/Component;)I"),
        method("broadcast", "(Lnet/kyori/adventure/text/Component;Ljava/lang/String;)I"),
        method("createInventory", "(Lorg/bukkit/inventory/InventoryHolder;Lorg/bukkit/event/inventory/InventoryType;"
            + "Lnet/kyori/adventure/text/Component;)Lorg/bukkit/inventory/Inventory;"),
        method("createInventory", "(Lorg/bukkit/inventory/InventoryHolder;I"
            + "Lnet/kyori/adventure/text/Component;)Lorg/bukkit/inventory/Inventory;"),
        method("motd", "()Lnet/kyori/adventure/text/Component;"),
        method("shutdownMessage", "()Lnet/kyori/adventure/text/Component;"),
        method("getTPS", "()[D"),
        method("getCommandMap", "()Lorg/bukkit/command/CommandMap;"),
        method("createProfile", "(Ljava/util/UUID;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("createProfile", "(Ljava/lang/String;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("createProfile", "(Ljava/util/UUID;Ljava/lang/String;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("getCurrentTick", "()I"),
        method("isStopping", "()Z")
    };

    @Override
    public boolean processClass(ClassNode node) {
        if (!BUKKIT.equals(node.name)) {
            return false;
        }
        boolean changed = false;
        for (Forward forward : METHODS) {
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
        int access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
        if (forward.varargs) {
            access |= Opcodes.ACC_VARARGS;
        }
        MethodNode method = new MethodNode(access, forward.name, forward.descriptor, forward.signature,
            forward.exceptions);
        InsnList code = method.instructions;
        Type[] arguments = Type.getArgumentTypes(forward.descriptor);
        int slot = 0;
        int stack = 0;
        for (Type argument : arguments) {
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
            stack += argument.getSize();
        }
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, forward.name, forward.descriptor, false));
        Type returned = Type.getReturnType(forward.descriptor);
        code.add(new InsnNode(returned.getOpcode(Opcodes.IRETURN)));
        method.maxStack = Math.max(stack, returned.getSize());
        method.maxLocals = slot;
        return method;
    }

    private static Forward method(String name, String descriptor) {
        return new Forward(name, descriptor, null, null, false);
    }

    private static Forward signed(String name, String descriptor, String signature) {
        return new Forward(name, descriptor, signature, null, false);
    }

    private static Forward throwing(String name, String descriptor, String exception) {
        return new Forward(name, descriptor, null, new String[]{exception}, false);
    }

    private static Forward varargs(String name, String descriptor) {
        return new Forward(name, descriptor, null, null, true);
    }

    private record Forward(String name, String descriptor, String signature, String[] exceptions, boolean varargs) {
    }
}
