/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.boot.asm;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

// Adds paper constructors that mixin cannot merge. Each one calls an existing constructor, then throws.
public class PaperConstructorImplementer implements Implementer {

    private static final Added[] ADDED = {
        added("org/bukkit/event/block/BlockCanBuildEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/entity/Player;Lorg/bukkit/block/data/BlockData;"
            + "ZLorg/bukkit/inventory/EquipmentSlot;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/block/BlockEvent.<init> (Lorg/bukkit/block/Block;)V"),
        added("org/bukkit/event/block/BlockCookEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/ItemStack;"
            + "Lorg/bukkit/inventory/CookingRecipe;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/block/BlockEvent.<init> (Lorg/bukkit/block/Block;)V"),
        added("org/bukkit/event/block/BlockDamageEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/block/Block;Lorg/bukkit/block/BlockFace;"
            + "Lorg/bukkit/inventory/ItemStack;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 2",
            "INVOKESPECIAL org/bukkit/event/block/BlockEvent.<init> (Lorg/bukkit/block/Block;)V"),
        added("org/bukkit/event/block/BlockMultiPlaceEvent",
            "(Ljava/util/List;Lorg/bukkit/block/Block;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/entity/Player;"
            + "ZLorg/bukkit/inventory/EquipmentSlot;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ICONST_0",
            "INVOKEINTERFACE java/util/List.get (I)Ljava/lang/Object;",
            "CHECKCAST org/bukkit/block/BlockState",
            "INVOKEINTERFACE org/bukkit/block/BlockState.getBlock ()Lorg/bukkit/block/Block;",
            "ALOAD 1",
            "ICONST_0",
            "INVOKEINTERFACE java/util/List.get (I)Ljava/lang/Object;",
            "CHECKCAST org/bukkit/block/BlockState",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 4",
            "ILOAD 5",
            "ALOAD 6",
            "INVOKESPECIAL org/bukkit/event/block/BlockPlaceEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/block/BlockState;Lorg/bukkit/block/Block;Lorg/bukkit/inventory/ItemStack;"
            + "Lorg/bukkit/entity/Player;ZLorg/bukkit/inventory/EquipmentSlot;)V"),
        added("org/bukkit/event/block/BlockPhysicsEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/block/data/BlockData;III)V",
            false,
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
        added("org/bukkit/event/block/BlockShearEntityEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/entity/Entity;Lorg/bukkit/inventory/ItemStack;Ljava/util/List;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/block/BlockEvent.<init> (Lorg/bukkit/block/Block;)V"),
        added("org/bukkit/event/block/SignChangeEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/entity/Player;Ljava/util/List;Lorg/bukkit/block/sign/Side;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/block/BlockEvent.<init> (Lorg/bukkit/block/Block;)V"),
        added("org/bukkit/event/block/SignChangeEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/entity/Player;Ljava/util/List;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "GETSTATIC org/bukkit/block/sign/Side.FRONT Lorg/bukkit/block/sign/Side;",
            "INVOKESPECIAL org/bukkit/event/block/SignChangeEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/entity/Player;Ljava/util/List;Lorg/bukkit/block/sign/Side;)V"),
        added("org/bukkit/event/entity/EntityBreakDoorEvent",
            "(Lorg/bukkit/entity/LivingEntity;Lorg/bukkit/block/Block;Lorg/bukkit/block/data/BlockData;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESPECIAL org/bukkit/event/entity/EntityChangeBlockEvent.<init> (Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/block/Block;Lorg/bukkit/block/data/BlockData;)V"),
        added("org/bukkit/event/entity/EntityDamageByEntityEvent",
            "(Lorg/bukkit/entity/Entity;Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/event/entity/EntityDamageEvent$DamageCause;Lorg/bukkit/damage/DamageSource;Ljava/util/Map;"
            + "Ljava/util/Map;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 4",
            "ALOAD 5",
            "ALOAD 6",
            "INVOKESPECIAL org/bukkit/event/entity/EntityDamageEvent.<init> (Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/event/entity/EntityDamageEvent$DamageCause;Lorg/bukkit/damage/DamageSource;Ljava/util/Map;"
            + "Ljava/util/Map;)V"),
        added("org/bukkit/event/entity/EntityDismountEvent",
            "(Lorg/bukkit/entity/Entity;Lorg/bukkit/entity/Entity;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/entity/EntityEvent.<init> (Lorg/bukkit/entity/Entity;)V"),
        added("org/bukkit/event/entity/EntityPortalEnterEvent",
            "(Lorg/bukkit/entity/Entity;Lorg/bukkit/Location;Lorg/bukkit/PortalType;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/entity/EntityEvent.<init> (Lorg/bukkit/entity/Entity;)V"),
        added("org/bukkit/event/entity/EntityPortalEvent",
            "(Lorg/bukkit/entity/Entity;Lorg/bukkit/Location;Lorg/bukkit/Location;IZILorg/bukkit/PortalType;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESPECIAL org/bukkit/event/entity/EntityTeleportEvent.<init> (Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/Location;Lorg/bukkit/Location;)V"),
        added("org/bukkit/event/entity/EntityRegainHealthEvent",
            "(Lorg/bukkit/entity/Entity;DLorg/bukkit/event/entity/EntityRegainHealthEvent$RegainReason;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/entity/EntityEvent.<init> (Lorg/bukkit/entity/Entity;)V"),
        added("org/bukkit/event/entity/EntityShootBowEvent",
            "(Lorg/bukkit/entity/LivingEntity;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/entity/Entity;F)V",
            false,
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
            false,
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
        added("org/bukkit/event/entity/EntityUnleashEvent",
            "(Lorg/bukkit/entity/Entity;Lorg/bukkit/event/entity/EntityUnleashEvent$UnleashReason;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/entity/EntityEvent.<init> (Lorg/bukkit/entity/Entity;)V"),
        added("org/bukkit/event/entity/PlayerDeathEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/damage/DamageSource;Ljava/util/List;"
            + "ILnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ILOAD 4",
            "ICONST_0",
            "ALOAD 5",
            "INVOKESPECIAL org/bukkit/event/entity/PlayerDeathEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Lorg/bukkit/damage/DamageSource;Ljava/util/List;IILnet/kyori/adventure/text/Component;)V"),
        added("org/bukkit/event/entity/PlayerDeathEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/damage/DamageSource;Ljava/util/List;"
            + "IILnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ILOAD 4",
            "ILOAD 5",
            "ICONST_0",
            "ICONST_0",
            "ALOAD 6",
            "INVOKESPECIAL org/bukkit/event/entity/PlayerDeathEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Lorg/bukkit/damage/DamageSource;Ljava/util/List;IIIILnet/kyori/adventure/text/Component;)V"),
        added("org/bukkit/event/entity/PlayerDeathEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/damage/DamageSource;Ljava/util/List;"
            + "IIIILnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ILOAD 4",
            "ILOAD 5",
            "ILOAD 6",
            "ILOAD 7",
            "ALOAD 8",
            "ICONST_1",
            "INVOKESPECIAL org/bukkit/event/entity/PlayerDeathEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Lorg/bukkit/damage/DamageSource;Ljava/util/List;IIIILnet/kyori/adventure/text/Component;Z)V"),
        added("org/bukkit/event/entity/PlayerDeathEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/damage/DamageSource;Ljava/util/List;"
            + "IIIILnet/kyori/adventure/text/Component;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ILOAD 4",
            "INVOKESPECIAL org/bukkit/event/entity/EntityDeathEvent.<init> (Lorg/bukkit/entity/LivingEntity;"
            + "Lorg/bukkit/damage/DamageSource;Ljava/util/List;I)V"),
        added("org/bukkit/event/entity/PlayerDeathEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/damage/DamageSource;Ljava/util/List;IIIILjava/lang/String;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ILOAD 4",
            "INVOKESPECIAL org/bukkit/event/entity/EntityDeathEvent.<init> (Lorg/bukkit/entity/LivingEntity;"
            + "Lorg/bukkit/damage/DamageSource;Ljava/util/List;I)V"),
        added("org/bukkit/event/inventory/FurnaceSmeltEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/ItemStack;"
            + "Lorg/bukkit/inventory/CookingRecipe;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 4",
            "INVOKESPECIAL org/bukkit/event/block/BlockCookEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/CookingRecipe;)V"),
        added("org/bukkit/event/inventory/FurnaceStartSmeltEvent",
            "(Lorg/bukkit/block/Block;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/CookingRecipe;I)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "INVOKESPECIAL org/bukkit/event/block/InventoryBlockStartEvent.<init> (Lorg/bukkit/block/Block;"
            + "Lorg/bukkit/inventory/ItemStack;)V"),
        added("org/bukkit/event/inventory/InventoryCloseEvent",
            "(Lorg/bukkit/inventory/InventoryView;Lorg/bukkit/event/inventory/InventoryCloseEvent$Reason;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/inventory/InventoryEvent.<init> (Lorg/bukkit/inventory/InventoryView;)V"),
        added("org/bukkit/event/player/AsyncPlayerPreLoginEvent",
            "(Ljava/lang/String;Ljava/net/InetAddress;Ljava/util/UUID;ZLcom/destroystokyo/paper/profile/PlayerProfile;"
            + ")V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 2",
            "ALOAD 3",
            "ILOAD 4",
            "ALOAD 5",
            "INVOKESPECIAL org/bukkit/event/player/AsyncPlayerPreLoginEvent.<init> (Ljava/lang/String;"
            + "Ljava/net/InetAddress;Ljava/net/InetAddress;Ljava/util/UUID;"
            + "ZLcom/destroystokyo/paper/profile/PlayerProfile;)V"),
        added("org/bukkit/event/player/AsyncPlayerPreLoginEvent",
            "(Ljava/lang/String;Ljava/net/InetAddress;Ljava/net/InetAddress;Ljava/util/UUID;"
            + "ZLcom/destroystokyo/paper/profile/PlayerProfile;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 4",
            "ILOAD 5",
            "ALOAD 6",
            "LDC \"\"",
            "INVOKESPECIAL org/bukkit/event/player/AsyncPlayerPreLoginEvent.<init> (Ljava/lang/String;"
            + "Ljava/net/InetAddress;Ljava/net/InetAddress;Ljava/util/UUID;"
            + "ZLcom/destroystokyo/paper/profile/PlayerProfile;Ljava/lang/String;)V"),
        added("org/bukkit/event/player/AsyncPlayerPreLoginEvent",
            "(Ljava/lang/String;Ljava/net/InetAddress;Ljava/net/InetAddress;Ljava/util/UUID;"
            + "ZLcom/destroystokyo/paper/profile/PlayerProfile;Ljava/lang/String;)V",
            false,
            "ALOAD 0",
            "ICONST_1",
            "INVOKESPECIAL org/bukkit/event/Event.<init> (Z)V"),
        added("org/bukkit/event/player/PlayerAdvancementDoneEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/advancement/Advancement;Lnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerExpChangeEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/entity/Entity;I)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerGameModeChangeEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/GameMode;Lorg/bukkit/event/player/PlayerGameModeChangeEvent$Cause;"
            + "Lnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerItemDamageEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/inventory/ItemStack;II)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerItemMendEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/inventory/ItemStack;Lorg/bukkit/inventory/EquipmentSlot;"
            + "Lorg/bukkit/entity/ExperienceOrb;II)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerJoinEvent",
            "(Lorg/bukkit/entity/Player;Lnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerKickEvent",
            "(Lorg/bukkit/entity/Player;Lnet/kyori/adventure/text/Component;Lnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerKickEvent",
            "(Lorg/bukkit/entity/Player;Lnet/kyori/adventure/text/Component;Lnet/kyori/adventure/text/Component;"
            + "Lorg/bukkit/event/player/PlayerKickEvent$Cause;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerLoginEvent",
            "(Lorg/bukkit/entity/Player;Ljava/lang/String;Ljava/net/InetAddress;"
            + "Lorg/bukkit/event/player/PlayerLoginEvent$Result;Lnet/kyori/adventure/text/Component;"
            + "Ljava/net/InetAddress;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "ALOAD 6",
            "INVOKESPECIAL org/bukkit/event/player/PlayerLoginEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Ljava/lang/String;Ljava/net/InetAddress;Ljava/net/InetAddress;)V"),
        added("org/bukkit/event/player/PlayerQuitEvent",
            "(Lorg/bukkit/entity/Player;Ljava/lang/String;Lorg/bukkit/event/player/PlayerQuitEvent$QuitReason;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerQuitEvent",
            "(Lorg/bukkit/entity/Player;Lnet/kyori/adventure/text/Component;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ACONST_NULL",
            "INVOKESPECIAL org/bukkit/event/player/PlayerQuitEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Lnet/kyori/adventure/text/Component;Lorg/bukkit/event/player/PlayerQuitEvent$QuitReason;)V"),
        added("org/bukkit/event/player/PlayerQuitEvent",
            "(Lorg/bukkit/entity/Player;Lnet/kyori/adventure/text/Component;"
            + "Lorg/bukkit/event/player/PlayerQuitEvent$QuitReason;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerRespawnEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/Location;"
            + "ZZLorg/bukkit/event/player/PlayerRespawnEvent$RespawnReason;"
            + "Lcom/google/common/collect/ImmutableSet$Builder;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerShearEntityEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/entity/Entity;Lorg/bukkit/inventory/ItemStack;"
            + "Lorg/bukkit/inventory/EquipmentSlot;Ljava/util/List;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/player/PlayerEvent.<init> (Lorg/bukkit/entity/Player;)V"),
        added("org/bukkit/event/player/PlayerTeleportEvent",
            "(Lorg/bukkit/entity/Player;Lorg/bukkit/Location;Lorg/bukkit/Location;"
            + "Lorg/bukkit/event/player/PlayerTeleportEvent$TeleportCause;Ljava/util/Set;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "ALOAD 2",
            "ALOAD 3",
            "INVOKESPECIAL org/bukkit/event/player/PlayerMoveEvent.<init> (Lorg/bukkit/entity/Player;"
            + "Lorg/bukkit/Location;Lorg/bukkit/Location;)V"),
        added("org/bukkit/event/player/PlayerUnleashEntityEvent",
            "(Lorg/bukkit/entity/Entity;Lorg/bukkit/entity/Player;Lorg/bukkit/inventory/EquipmentSlot;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "GETSTATIC org/bukkit/event/entity/EntityUnleashEvent$UnleashReason.PLAYER_UNLEASH "
            + "Lorg/bukkit/event/entity/EntityUnleashEvent$UnleashReason;",
            "ILOAD 4",
            "INVOKESPECIAL org/bukkit/event/entity/EntityUnleashEvent.<init> (Lorg/bukkit/entity/Entity;"
            + "Lorg/bukkit/event/entity/EntityUnleashEvent$UnleashReason;Z)V"),
        added("org/bukkit/event/server/BroadcastMessageEvent",
            "(Lnet/kyori/adventure/text/Component;Ljava/util/Set;)V",
            false,
            "ALOAD 0",
            "ICONST_0",
            "ALOAD 1",
            "ALOAD 2",
            "INVOKESPECIAL org/bukkit/event/server/BroadcastMessageEvent.<init> (ZLnet/kyori/adventure/text/Component;"
            + "Ljava/util/Set;)V"),
        added("org/bukkit/event/server/BroadcastMessageEvent",
            "(ZLnet/kyori/adventure/text/Component;Ljava/util/Set;)V",
            false,
            "ALOAD 0",
            "ILOAD 1",
            "INVOKESPECIAL org/bukkit/event/server/ServerEvent.<init> (Z)V"),
        added("org/bukkit/event/server/ServerListPingEvent",
            "(Ljava/net/InetAddress;Lnet/kyori/adventure/text/Component;II)V",
            false,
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
            false,
            "ALOAD 0",
            "ICONST_1",
            "INVOKESPECIAL org/bukkit/event/server/ServerEvent.<init> (Z)V"),
        added("org/bukkit/event/server/TabCompleteEvent",
            "(Lorg/bukkit/command/CommandSender;Ljava/lang/String;Ljava/util/List;ZLorg/bukkit/Location;)V",
            false,
            "ALOAD 0",
            "INVOKESPECIAL org/bukkit/event/Event.<init> ()V"),
        added("org/bukkit/event/vehicle/VehicleBlockCollisionEvent",
            "(Lorg/bukkit/entity/Vehicle;Lorg/bukkit/block/Block;Lorg/bukkit/util/Vector;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/vehicle/VehicleCollisionEvent.<init> (Lorg/bukkit/entity/Vehicle;)V"),
        added("org/bukkit/event/vehicle/VehicleExitEvent",
            "(Lorg/bukkit/entity/Vehicle;Lorg/bukkit/entity/LivingEntity;Z)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/vehicle/VehicleEvent.<init> (Lorg/bukkit/entity/Vehicle;)V"),
        added("org/bukkit/event/weather/ThunderChangeEvent",
            "(Lorg/bukkit/World;ZLorg/bukkit/event/weather/ThunderChangeEvent$Cause;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/weather/WeatherEvent.<init> (Lorg/bukkit/World;)V"),
        added("org/bukkit/event/weather/WeatherChangeEvent",
            "(Lorg/bukkit/World;ZLorg/bukkit/event/weather/WeatherChangeEvent$Cause;)V",
            false,
            "ALOAD 0",
            "ALOAD 1",
            "INVOKESPECIAL org/bukkit/event/weather/WeatherEvent.<init> (Lorg/bukkit/World;)V"),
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
        if (step.startsWith("LDC ")) {
            code.add(new LdcInsnNode(unquote(step.substring(4))));
            return stack + 1;
        }
        if (step.startsWith("GETSTATIC ") || step.startsWith("GETFIELD ")) {
            Member member = member(step);
            int opcode = step.startsWith("GETSTATIC ") ? Opcodes.GETSTATIC : Opcodes.GETFIELD;
            code.add(new FieldInsnNode(opcode, member.owner, member.name, member.descriptor));
            int change = Type.getType(member.descriptor).getSize();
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
