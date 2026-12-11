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
        method("getPluginsFolder", "()Ljava/io/File;"),
        method("getVersionMessage", "()Ljava/lang/String;"),
        method("getMinecraftVersion", "()Ljava/lang/String;"),
        method("broadcast", "(Lnet/md_5/bungee/api/chat/BaseComponent;)V"),
        varargs("broadcast", "([Lnet/md_5/bungee/api/chat/BaseComponent;)V"),
        method("getPlayerUniqueId", "(Ljava/lang/String;)Ljava/util/UUID;"),
        method("isTickingWorlds", "()Z"),
        method("getWorld", "(Lorg/bukkit/NamespacedKey;)Lorg/bukkit/World;"),
        method("getWorld", "(Lnet/kyori/adventure/key/Key;)Lorg/bukkit/World;"),
        method("createExplorerMap", "(Lorg/bukkit/World;Lorg/bukkit/Location;"
            + "Lorg/bukkit/generator/structure/StructureType;Lorg/bukkit/map/MapCursor$Type;)"
            + "Lorg/bukkit/inventory/ItemStack;"),
        method("createExplorerMap", "(Lorg/bukkit/World;Lorg/bukkit/Location;"
            + "Lorg/bukkit/generator/structure/StructureType;Lorg/bukkit/map/MapCursor$Type;IZ)"
            + "Lorg/bukkit/inventory/ItemStack;"),
        method("updateResources", "()V"),
        method("updateRecipes", "()V"),
        method("addRecipe", "(Lorg/bukkit/inventory/Recipe;Z)Z"),
        method("removeRecipe", "(Lorg/bukkit/NamespacedKey;Z)Z"),
        method("broadcast", "(Lnet/kyori/adventure/text/Component;)I"),
        method("broadcast", "(Lnet/kyori/adventure/text/Component;Ljava/lang/String;)I"),
        method("getOfflinePlayerIfCached", "(Ljava/lang/String;)Lorg/bukkit/OfflinePlayer;"),
        signed("getBanList", "(Lio/papermc/paper/ban/BanListType;)Lorg/bukkit/BanList;",
            "<B::Lorg/bukkit/BanList<TE;>;E:Ljava/lang/Object;>(Lio/papermc/paper/ban/BanListType<TB;>;)TB;"),
        signed("createCommandSender", "(Ljava/util/function/Consumer;)Lorg/bukkit/command/CommandSender;",
            "(Ljava/util/function/Consumer<-Lnet/kyori/adventure/text/Component;>;)Lorg/bukkit/command/CommandSender;"),
        method("createInventory", "(Lorg/bukkit/inventory/InventoryHolder;Lorg/bukkit/event/inventory/InventoryType;"
            + "Lnet/kyori/adventure/text/Component;)Lorg/bukkit/inventory/Inventory;"),
        throwing("createInventory", "(Lorg/bukkit/inventory/InventoryHolder;ILnet/kyori/adventure/text/Component;)"
            + "Lorg/bukkit/inventory/Inventory;", "java/lang/IllegalArgumentException"),
        method("createMerchant", "(Lnet/kyori/adventure/text/Component;)Lorg/bukkit/inventory/Merchant;"),
        method("motd", "()Lnet/kyori/adventure/text/Component;"),
        method("motd", "(Lnet/kyori/adventure/text/Component;)V"),
        method("shutdownMessage", "()Lnet/kyori/adventure/text/Component;"),
        method("getTPS", "()[D"),
        method("getTickTimes", "()[J"),
        method("getAverageTickTime", "()D"),
        method("getCommandMap", "()Lorg/bukkit/command/CommandMap;"),
        method("reloadPermissions", "()V"),
        method("reloadCommandAliases", "()Z"),
        method("suggestPlayerNamesWhenNullTabCompletions", "()Z"),
        method("getPermissionMessage", "()Ljava/lang/String;"),
        method("permissionMessage", "()Lnet/kyori/adventure/text/Component;"),
        method("createProfile", "(Ljava/util/UUID;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("createProfile", "(Ljava/lang/String;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("createProfile", "(Ljava/util/UUID;Ljava/lang/String;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("createProfileExact",
            "(Ljava/util/UUID;Ljava/lang/String;)Lcom/destroystokyo/paper/profile/PlayerProfile;"),
        method("getCurrentTick", "()I"),
        method("isStopping", "()Z"),
        method("getMobGoals", "()Lcom/destroystokyo/paper/entity/ai/MobGoals;"),
        method("getDatapackManager", "()Lio/papermc/paper/datapack/DatapackManager;"),
        method("getPotionBrewer", "()Lorg/bukkit/potion/PotionBrewer;"),
        method("getRegionScheduler", "()Lio/papermc/paper/threadedregions/scheduler/RegionScheduler;"),
        method("getAsyncScheduler", "()Lio/papermc/paper/threadedregions/scheduler/AsyncScheduler;"),
        method("getGlobalRegionScheduler", "()Lio/papermc/paper/threadedregions/scheduler/GlobalRegionScheduler;"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/World;Lio/papermc/paper/math/Position;)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/World;Lio/papermc/paper/math/Position;I)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/Location;)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/Location;I)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/block/Block;)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/World;II)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/World;III)Z"),
        method("isOwnedByCurrentRegion", "(Lorg/bukkit/entity/Entity;)Z")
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
