/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import io.papermc.paper.potion.SuspiciousEffectEntry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.ban.ProfileBanList;
import org.bukkit.craftbukkit.v.CraftEquipmentSlot;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.ban.CraftProfileBanList;
import org.bukkit.craftbukkit.v.inventory.CraftEntityEquipment;
import org.bukkit.craftbukkit.v.inventory.CraftInventoryFurnace;
import org.bukkit.craftbukkit.v.inventory.CraftItemType;
import org.bukkit.craftbukkit.v.inventory.CraftMetaBlockState;
import org.bukkit.craftbukkit.v.inventory.CraftMetaCompass;
import org.bukkit.craftbukkit.v.inventory.CraftMetaShield;
import org.bukkit.craftbukkit.v.inventory.CraftMetaSpawnEgg;
import org.bukkit.craftbukkit.v.inventory.CraftMetaSuspiciousStew;
import org.bukkit.craftbukkit.v.inventory.trim.CraftTrimMaterial;
import org.bukkit.craftbukkit.v.inventory.trim.CraftTrimPattern;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataContainer;
import org.bukkit.craftbukkit.v.projectiles.CraftBlockProjectileSource;
import org.bukkit.craftbukkit.v.scheduler.CraftScheduler;
import org.bukkit.craftbukkit.v.util.CraftIconCache;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Vector;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

public final class PaperSimpleApis {

    private PaperSimpleApis() {
    }

    public static Executor mainThreadExecutor(CraftScheduler scheduler, Plugin plugin) {
        Preconditions.checkArgument(plugin != null, "Plugin cannot be null");
        return command -> {
            Preconditions.checkArgument(command != null, "Command cannot be null");
            scheduler.runTask(plugin, command);
        };
    }

    public static String iconData(CraftIconCache cache) {
        if (cache.value == null) {
            return null;
        }
        return "data:image/png;base64," + new String(Base64.getEncoder().encode(cache.value), StandardCharsets.UTF_8);
    }

    public static byte[] serializePersistentBytes(CraftPersistentDataContainer container) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(output)) {
            NbtIo.write(container.toTagCompound(), data);
        }
        return output.toByteArray();
    }

    public static void readPersistentBytes(CraftPersistentDataContainer container, byte[] bytes, boolean clear)
        throws IOException {
        if (clear) {
            for (NamespacedKey key : container.getKeys()) {
                container.remove(key);
            }
        }
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            CompoundTag compound = NbtIo.read(input, NbtAccounter.unlimitedHeap());
            container.putAll(compound);
        }
    }

    public static boolean isFuel(ItemStack stack) {
        return stack != null
            && !stack.getType().isEmpty()
            && AbstractFurnaceBlockEntity.isFuel(org.bukkit.craftbukkit.v.inventory.CraftItemStack.asNMSCopy(stack));
    }

    public static boolean canSmelt(CraftInventoryFurnace inventory, ItemStack stack) {
        if (stack == null || stack.getType().isEmpty() || Bukkit.getWorlds().isEmpty()) {
            return false;
        }
        var level = ((CraftWorld) Bukkit.getWorlds().get(0)).getHandle();
        RecipeType<?> type = recipeType(inventory.getInventory());
        return level.getRecipeManager().getRecipeFor(
            (RecipeType) type,
            new SingleRecipeInput(org.bukkit.craftbukkit.v.inventory.CraftItemStack.asNMSCopy(stack)),
            level
        ).isPresent();
    }

    public static float entityDropChance(CraftEntityEquipment equipment, EquipmentSlot slot) {
        Preconditions.checkArgument(slot != null, "slot must not be null");
        net.minecraft.world.entity.LivingEntity handle =
            ((org.bukkit.craftbukkit.v.entity.CraftLivingEntity) equipment.getHolder()).getHandle();
        if (!(handle instanceof net.minecraft.world.entity.Mob mob)) {
            return 1.0F;
        }
        return mob.getEquipmentDropChance(CraftEquipmentSlot.getNMS(slot));
    }

    public static void entityDropChance(CraftEntityEquipment equipment, EquipmentSlot slot, float chance) {
        Preconditions.checkArgument(slot != null, "slot must not be null");
        net.minecraft.world.entity.LivingEntity handle =
            ((org.bukkit.craftbukkit.v.entity.CraftLivingEntity) equipment.getHolder()).getHandle();
        Preconditions.checkArgument(
            handle instanceof net.minecraft.world.entity.Mob,
            "Cannot set drop chance for non-Mob entity"
        );
        ((net.minecraft.world.entity.Mob) handle).setDropChance(CraftEquipmentSlot.getNMS(slot), chance);
    }

    public static <T extends Projectile> T launchProjectile(
        CraftBlockProjectileSource source,
        Class<? extends T> projectile,
        Vector velocity,
        Consumer<? super T> function
    ) {
        T launched = source.launchProjectile(projectile, velocity);
        if (function != null && launched != null) {
            function.accept(launched);
        }
        return launched;
    }

    public static org.bukkit.BanEntry addProfileBan(
        CraftProfileBanList list,
        PlayerProfile target,
        String reason,
        java.util.Date expires,
        String source
    ) {
        Preconditions.checkArgument(target != null, "PlayerProfile cannot be null");
        Preconditions.checkArgument(target.getId() != null, "The PlayerProfile UUID cannot be null");
        return list.addBan(PaperSkullProfiles.toGameProfile(target), reason, expires, source);
    }

    public static boolean isDyed(org.bukkit.inventory.meta.LeatherArmorMeta meta) {
        return meta.isDyed();
    }

    public static boolean isLodestoneCompass(CraftMetaCompass compass) {
        return compass.hasLodestone() || !compass.isLodestoneTracked();
    }

    public static void clearLodestone(CraftMetaCompass compass) {
        compass.setLodestone(null);
        compass.setLodestoneTracked(true);
    }

    public static boolean addStewEffect(CraftMetaSuspiciousStew stew, SuspiciousEffectEntry entry, boolean overwrite) {
        Preconditions.checkArgument(entry != null, "Suspicious effect entry cannot be null");
        return stew.addCustomEffect(new PotionEffect(entry.effect(), entry.duration(), 0), overwrite);
    }

    public static EntityType customSpawnedType(CompoundTag entityTag) {
        if (entityTag == null) {
            return null;
        }
        String id = entityTag.getString("id");
        NamespacedKey key = NamespacedKey.fromString(id);
        if (key == null || !"minecraft".equals(key.getNamespace())) {
            return null;
        }
        return EntityType.fromName(key.getKey());
    }

    public static void setCustomSpawnedType(
        CompoundTag entityTag,
        EntityType type,
        java.util.function.Consumer<CompoundTag> store
    ) {
        if (type == null) {
            if (entityTag != null) {
                entityTag.remove("id");
            }
            return;
        }
        CompoundTag tag = entityTag == null ? new CompoundTag() : entityTag;
        tag.putString("id", type.getKey().toString());
        store.accept(tag);
    }

    public static Multimap<Attribute, AttributeModifier> defaultAttributes(CraftItemType<?> type) {
        ImmutableMultimap.Builder<Attribute, AttributeModifier> builder = ImmutableMultimap.builder();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            try {
                builder.putAll(type.getDefaultAttributeModifiers(slot));
            } catch (IllegalArgumentException ignored) {
                // BODY and other non-equipment slots are not accepted by the 1.21.1 slot mapper.
            }
        }
        return builder.build();
    }

    public static ItemRarity itemRarity(CraftItemType<?> type) {
        Item item = type.getHandle();
        var rarity = item.components().get(DataComponents.RARITY);
        return rarity == null ? null : ItemRarity.valueOf(rarity.name());
    }

    public static net.kyori.adventure.text.Component trimDescription(CraftTrimPattern pattern) {
        return PaperAdventure.toAdventure(pattern.getHandle().description());
    }

    public static net.kyori.adventure.text.Component trimDescription(CraftTrimMaterial material) {
        return PaperAdventure.toAdventure(material.getHandle().description());
    }

    private static RecipeType<?> recipeType(net.minecraft.world.Container container) {
        if (container instanceof net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity) {
            return RecipeType.BLASTING;
        }
        if (container instanceof net.minecraft.world.level.block.entity.SmokerBlockEntity) {
            return RecipeType.SMOKING;
        }
        return RecipeType.SMELTING;
    }
}
