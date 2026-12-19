/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

// Adds paper constructors that mixin cannot merge. A constructor returns when its arguments reach an existing one.
public class PaperConstructorImplementer implements Implementer {

    private static final Added[] ADDED = {
        added("org/bukkit/event/block/BlockPhysicsEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/block/data/BlockData;III)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 1",
            "INVOKEINTERFACE org/bukkit/block/Block.getWorld ()Lorg/bukkit/World;",
            "ILOAD 3",
            "ILOAD 4",
            "ILOAD 5",
            "INVOKEINTERFACE org/bukkit/World.getBlockAt (III)Lorg/bukkit/block/Block;",
            "INVOKESPECIAL org/bukkit/event/block/BlockPhysicsEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/block/data/BlockData;Lorg/bukkit/block/Block;)V"),
        added("org/bukkit/event/block/SignChangeEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/entity/Player;Ljava/util/List;Lorg/bukkit/block/sign/Side;)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.writeLines "
            + "(Ljava/util/List;)[Ljava/lang/String;",
            "ALOAD 4",
            "INVOKESPECIAL org/bukkit/event/block/SignChangeEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/entity/Player;[Ljava/lang/String;Lorg/bukkit/block/sign/Side;)V"),
        added("org/bukkit/event/block/SignChangeEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/entity/Player;Ljava/util/List;)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.writeLines "
            + "(Ljava/util/List;)[Ljava/lang/String;",
            "INVOKESPECIAL org/bukkit/event/block/SignChangeEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/entity/Player;[Ljava/lang/String;)V"),
        added("org/bukkit/event/entity/EntityBreakDoorEvent",
            "(Lorg/bukkit/entity/LivingEntity;Lorg/bukkit/block/Block;Lorg/bukkit/block/data/BlockData;)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESPECIAL org/bukkit/event/entity/EntityChangeBlockEvent.<init> (Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/block/Block;Lorg/bukkit/block/data/BlockData;)V"),
        added("org/bukkit/event/entity/EntityShootBowEvent",
            "(Lorg/bukkit/entity/LivingEntity;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/entity/Entity;F)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "NEW org/bukkit/inventory/ItemStack",
            "DUP",
            "GETSTATIC org/bukkit/Material.AIR Lorg/bukkit/Material;",
            "INVOKESPECIAL org/bukkit/inventory/ItemStack.<init> (Lorg/bukkit/Material;)V",
            "ALOAD 3",
            "FLOAD 4",
            "INVOKESPECIAL org/bukkit/event/entity/EntityShootBowEvent.<init> (Lorg/bukkit/entity/LivingEntity;"
            + "Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/entity/Entity;F)V"),
        added("org/bukkit/event/entity/EntityShootBowEvent",
            "(Lorg/bukkit/entity/LivingEntity;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/ItemStack;"
            + "Lorg/bukkit/entity/Entity;F)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 4",
            "GETSTATIC org/bukkit/inventory/EquipmentSlot.HAND Lorg/bukkit/inventory/EquipmentSlot;",
            "FLOAD 5",
            "ICONST_1",
            "INVOKESPECIAL org/bukkit/event/entity/EntityShootBowEvent.<init> (Lorg/bukkit/entity/LivingEntity;"
            + "Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/inventory/EquipmentSlot;FZ)V"),
        added("org/bukkit/event/player/PlayerEvent",
            "(Lorg/bukkit/entity/Player;Z)V",
            true,
            "ALOAD 0",
            "ILOAD 2",
            "INVOKESPECIAL org/bukkit/event/Event.<init> (Z)V",
            "ALOAD 0",
            "ALOAD 1",
            "PUTFIELD org/bukkit/event/player/PlayerEvent.player Lorg/bukkit/entity/Player;"),
        added("org/bukkit/event/player/PlayerJoinEvent",
            "(Lorg/bukkit/entity/Player;Lnet/kyori/adventure/text/Component;)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.write "
            + "(Lnet/kyori/adventure/text/Component;)Ljava/lang/String;",
            "INVOKESPECIAL org/bukkit/event/player/PlayerJoinEvent.<init> "
            + "(Lorg/bukkit/entity/Player;Ljava/lang/String;)V"),
        added("org/bukkit/event/player/PlayerLoginEvent",
            "(Lorg/bukkit/entity/Player;Ljava/lang/String;Ljava/net/InetAddress;"
            + "Lorg/bukkit/event/player/PlayerLoginEvent$Result;Lnet/kyori/adventure/text/Component;"
            + "Ljava/net/InetAddress;)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 4",
            "ALOAD 5",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.write "
            + "(Lnet/kyori/adventure/text/Component;)Ljava/lang/String;",
            "ALOAD 6",
            "INVOKESPECIAL org/bukkit/event/player/PlayerLoginEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Ljava/lang/String;Ljava/net/InetAddress;Lorg/bukkit/event/player/PlayerLoginEvent$Result;"
            + "Ljava/lang/String;Ljava/net/InetAddress;)V"),
        added("org/bukkit/event/server/BroadcastMessageEvent",
            "(Lnet/kyori/adventure/text/Component;Ljava/util/Set;)V",
            true,
            "ALOAD 0",
            "ICONST_0",
            "ALOAD 1",
            "ALOAD 2",
            "INVOKESPECIAL org/bukkit/event/server/BroadcastMessageEvent.<init> (ZLnet/kyori/adventure/text/Component;"
            + "Ljava/util/Set;)V"),
        added("org/bukkit/event/server/BroadcastMessageEvent",
            "(ZLnet/kyori/adventure/text/Component;Ljava/util/Set;)V",
            true,
            "ALOAD 0",
            "ILOAD 1",
            "ALOAD 2",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.write "
            + "(Lnet/kyori/adventure/text/Component;)Ljava/lang/String;",
            "ALOAD 3",
            "INVOKESPECIAL org/bukkit/event/server/BroadcastMessageEvent.<init> "
            + "(ZLjava/lang/String;Ljava/util/Set;)V"),
        added("org/bukkit/event/server/ServerListPingEvent",
            "(Ljava/net/InetAddress;Lnet/kyori/adventure/text/Component;II)V",
            true,
            "ALOAD 0",
            "LDC \"\"",
            "ALOAD 1",
            "ALOAD 2",
            "ILOAD 3",
            "ILOAD 4",
            "INVOKESPECIAL org/bukkit/event/server/ServerListPingEvent.<init> (Ljava/lang/String;Ljava/net/InetAddress;"
            + "Lnet/kyori/adventure/text/Component;II)V"),
        added("org/bukkit/event/server/ServerListPingEvent",
            "(Ljava/lang/String;Ljava/net/InetAddress;Lnet/kyori/adventure/text/Component;II)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.write "
            + "(Lnet/kyori/adventure/text/Component;)Ljava/lang/String;",
            "ILOAD 4",
            "ILOAD 5",
            "INVOKESPECIAL org/bukkit/event/server/ServerListPingEvent.<init> (Ljava/lang/String;"
            + "Ljava/net/InetAddress;Ljava/lang/String;II)V"),
        added("org/bukkit/Vibration",
            "(Lorg/bukkit/Vibration$Destination;I)V",
            true,
            "ALOAD 0",
            "NEW org/bukkit/Location",
            "DUP",
            "ACONST_NULL",
            "DCONST_0",
            "DCONST_0",
            "DCONST_0",
            "INVOKESPECIAL org/bukkit/Location.<init> (Lorg/bukkit/World;DDD)V",
            "ALOAD 1",
            "ILOAD 2",
            "INVOKESPECIAL org/bukkit/Vibration.<init> (Lorg/bukkit/Location;Lorg/bukkit/Vibration$Destination;I)V"),
        added("org/bukkit/attribute/AttributeModifier",
            "(Lorg/bukkit/NamespacedKey;DLorg/bukkit/attribute/AttributeModifier$Operation;)V",
            true,
            "ALOAD 0",
            "ALOAD 1",
            "DLOAD 2",
            "ALOAD 4",
            "GETSTATIC org/bukkit/inventory/EquipmentSlotGroup.ANY Lorg/bukkit/inventory/EquipmentSlotGroup;",
            "INVOKESPECIAL org/bukkit/attribute/AttributeModifier.<init> (Lorg/bukkit/NamespacedKey;"
            + "DLorg/bukkit/attribute/AttributeModifier$Operation;Lorg/bukkit/inventory/EquipmentSlotGroup;)V"),
        added("org/bukkit/map/MapCursor",
            "(BBBBZLnet/kyori/adventure/text/Component;)V",
            true,
            "ALOAD 0",
            "ILOAD 1",
            "ILOAD 2",
            "ILOAD 3",
            "ILOAD 4",
            "ILOAD 5",
            "ALOAD 6",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.write "
            + "(Lnet/kyori/adventure/text/Component;)Ljava/lang/String;",
            "INVOKESPECIAL org/bukkit/map/MapCursor.<init> (BBBBZLjava/lang/String;)V"),
        added("org/bukkit/map/MapCursor",
            "(BBBLorg/bukkit/map/MapCursor$Type;ZLnet/kyori/adventure/text/Component;)V",
            true,
            "ALOAD 0",
            "ILOAD 1",
            "ILOAD 2",
            "ILOAD 3",
            "ALOAD 4",
            "ILOAD 5",
            "ALOAD 6",
            "INVOKESTATIC io/izzel/arclight/common/paper/PaperJoinMessages.write "
            + "(Lnet/kyori/adventure/text/Component;)Ljava/lang/String;",
            "INVOKESPECIAL org/bukkit/map/MapCursor.<init> (BBBLorg/bukkit/map/MapCursor$Type;"
            + "ZLjava/lang/String;)V"),
        added("org/bukkit/plugin/UnknownDependencyException",
            "(Ljava/util/Collection;Ljava/lang/String;)V",
            true,
            "ALOAD 0",
            "LDC \", \"",
            "ALOAD 1",
            "INVOKESTATIC java/lang/String.join (Ljava/lang/CharSequence;Ljava/lang/Iterable;)Ljava/lang/String;",
            "ALOAD 2",
            "INVOKEDYNAMIC makeConcatWithConstants (Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"
            + " Unknown/missing dependency plugins: [\u0001]. Please download and install these plugins to "
            + "run '\u0001'.",
            "INVOKESPECIAL org/bukkit/plugin/UnknownDependencyException.<init> (Ljava/lang/String;)V"),
        added("org/bukkit/plugin/messaging/ChannelNameTooLongException",
            "(ILjava/lang/String;)V",
            true,
            "ALOAD 0",
            "GETSTATIC org/bukkit/plugin/messaging/Messenger.MAX_CHANNEL_SIZE I",
            "ILOAD 1",
            "ALOAD 2",
            "INVOKEDYNAMIC makeConcatWithConstants (IILjava/lang/String;)Ljava/lang/String;"
            + " Attempted to send a Plugin Message to a channel that was too large. The maximum length a channel "
            + "may be is \u0001 chars (attempted \u0001 - '\u0001.",
            "INVOKESPECIAL java/lang/RuntimeException.<init> (Ljava/lang/String;)V")
    };

    @Override
    public boolean processClass(ClassNode node) {
        boolean changed = false;
        for (Added added : ADDED) {
            if (!added.owner.equals(node.name) || hasConstructor(node, added.descriptor)) {
                continue;
            }
            node.methods.add(constructor(added));
            changed = true;
        }
        return changed;
    }

    private static boolean hasConstructor(ClassNode node, String descriptor) {
        for (MethodNode method : node.methods) {
            if (method.name.equals("<init>") && method.desc.equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode constructor(Added added) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", added.descriptor, null, null);
        InsnList code = method.instructions;
        int stack = 0;
        int max = 0;
        for (String step : added.steps) {
            stack = emit(code, step, stack);
            if (stack < 0) {
                throw new IllegalStateException(added.owner + added.descriptor);
            }
            max = Math.max(max, stack);
        }
        if (added.builds) {
            code.add(new InsnNode(Opcodes.RETURN));
        } else {
            code.add(new TypeInsnNode(Opcodes.NEW, "java/lang/UnsupportedOperationException"));
            code.add(new InsnNode(Opcodes.DUP));
            code.add(new LdcInsnNode("UNSUPPORTED"));
            code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/UnsupportedOperationException", "<init>",
                "(Ljava/lang/String;)V", false));
            code.add(new InsnNode(Opcodes.ATHROW));
            max = Math.max(max, stack + 3);
        }
        method.maxStack = max;
        method.maxLocals = Type.getArgumentsAndReturnSizes(added.descriptor) >> 2;
        return method;
    }

    private static int emit(InsnList code, String step, int stack) {
        if (step.startsWith("ALOAD ")) {
            code.add(new VarInsnNode(Opcodes.ALOAD, Integer.parseInt(step.substring(6))));
            return stack + 1;
        }
        if (step.startsWith("ILOAD ")) {
            code.add(new VarInsnNode(Opcodes.ILOAD, Integer.parseInt(step.substring(6))));
            return stack + 1;
        }
        if (step.startsWith("FLOAD ")) {
            code.add(new VarInsnNode(Opcodes.FLOAD, Integer.parseInt(step.substring(6))));
            return stack + 1;
        }
        if (step.startsWith("DLOAD ")) {
            code.add(new VarInsnNode(Opcodes.DLOAD, Integer.parseInt(step.substring(6))));
            return stack + 2;
        }
        if (step.equals("ICONST_0") || step.equals("ICONST_1") || step.equals("ACONST_NULL")) {
            code.add(new InsnNode(step.equals("ICONST_0") ? Opcodes.ICONST_0
                : step.equals("ICONST_1") ? Opcodes.ICONST_1 : Opcodes.ACONST_NULL));
            return stack + 1;
        }
        if (step.equals("DCONST_0")) {
            code.add(new InsnNode(Opcodes.DCONST_0));
            return stack + 2;
        }
        if (step.equals("DUP")) {
            code.add(new InsnNode(Opcodes.DUP));
            return stack + 1;
        }
        if (step.startsWith("NEW ")) {
            code.add(new TypeInsnNode(Opcodes.NEW, step.substring(4)));
            return stack + 1;
        }
        if (step.startsWith("CHECKCAST ")) {
            code.add(new TypeInsnNode(Opcodes.CHECKCAST, step.substring(10)));
            return stack;
        }
        if (step.startsWith("ANEWARRAY ")) {
            code.add(new TypeInsnNode(Opcodes.ANEWARRAY, step.substring(10)));
            return stack;
        }
        if (step.equals("AASTORE")) {
            code.add(new InsnNode(Opcodes.AASTORE));
            return stack - 3;
        }
        if (step.startsWith("INVOKEDYNAMIC ")) {
            return emitConcat(code, step.substring("INVOKEDYNAMIC ".length()), stack);
        }
        if (step.startsWith("LDC ")) {
            code.add(new LdcInsnNode(unquote(step.substring(4))));
            return stack + 1;
        }
        if (step.startsWith("GETSTATIC ") || step.startsWith("GETFIELD ") || step.startsWith("PUTFIELD ")) {
            Member member = member(step);
            int opcode = step.startsWith("GETSTATIC ") ? Opcodes.GETSTATIC
                : step.startsWith("GETFIELD ") ? Opcodes.GETFIELD : Opcodes.PUTFIELD;
            code.add(new FieldInsnNode(opcode, member.owner, member.name, member.descriptor));
            int change = Type.getType(member.descriptor).getSize();
            if (opcode == Opcodes.PUTFIELD) {
                return stack - 1 - change;
            }
            return opcode == Opcodes.GETFIELD ? stack - 1 + change : stack + change;
        }
        if (step.startsWith("INVOKE")) {
            Member member = member(step);
            int opcode = opcode(step);
            code.add(new MethodInsnNode(opcode, member.owner, member.name, member.descriptor,
                opcode == Opcodes.INVOKEINTERFACE));
            int popped = opcode == Opcodes.INVOKESTATIC ? 0 : 1;
            for (Type argument : Type.getArgumentTypes(member.descriptor)) {
                popped += argument.getSize();
            }
            return stack - popped + Type.getReturnType(member.descriptor).getSize();
        }
        throw new IllegalArgumentException(step);
    }

    private static int emitConcat(InsnList code, String body, int stack) {
        int space = body.indexOf(' ');
        String name = body.substring(0, space);
        String rest = body.substring(space + 1);
        int descEnd = rest.indexOf(' ');
        String descriptor = rest.substring(0, descEnd);
        String recipe = rest.substring(descEnd + 1);
        code.add(new InvokeDynamicInsnNode(name, descriptor, new Handle(Opcodes.H_INVOKESTATIC,
            "java/lang/invoke/StringConcatFactory", "makeConcatWithConstants",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                + "Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/invoke/CallSite;",
            false), recipe));
        int popped = 0;
        for (Type argument : Type.getArgumentTypes(descriptor)) {
            popped += argument.getSize();
        }
        return stack - popped + Type.getReturnType(descriptor).getSize();
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
            return value.substring(1, value.length() - 1);
        }
        throw new IllegalArgumentException(value);
    }

    private static int opcode(String step) {
        if (step.startsWith("INVOKESPECIAL ")) {
            return Opcodes.INVOKESPECIAL;
        }
        if (step.startsWith("INVOKEVIRTUAL ")) {
            return Opcodes.INVOKEVIRTUAL;
        }
        if (step.startsWith("INVOKEINTERFACE ")) {
            return Opcodes.INVOKEINTERFACE;
        }
        if (step.startsWith("INVOKESTATIC ")) {
            return Opcodes.INVOKESTATIC;
        }
        throw new IllegalArgumentException(step);
    }

    private static Member member(String step) {
        String body = step.substring(step.indexOf(' ') + 1);
        int space = body.lastIndexOf(' ');
        String descriptor = body.substring(space + 1);
        String ownerName = body.substring(0, space);
        int dot = ownerName.lastIndexOf('.');
        return new Member(ownerName.substring(0, dot), ownerName.substring(dot + 1), descriptor);
    }

    private static Added added(String owner, String descriptor, boolean builds, String... steps) {
        return new Added(owner, descriptor, builds, steps);
    }

    private record Added(String owner, String descriptor, boolean builds, String... steps) {
    }

    private record Member(String owner, String name, String descriptor) {
    }
}
