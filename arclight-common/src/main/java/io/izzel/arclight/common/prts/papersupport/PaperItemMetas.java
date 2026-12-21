/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.Namespaced;
import com.destroystokyo.paper.NamespacedTag;
import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.item.AdventureModePredicateBridge;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import net.minecraft.advancements.critereon.BlockPredicate;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.AdventureModePredicate;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Block;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.craftbukkit.v.block.CraftBlockType;
import org.bukkit.craftbukkit.v.util.CraftChatMessage;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class PaperItemMetas {

    private PaperItemMetas() {
    }

    public static Set<Material> getCanDestroy(DataComponentPatch.Builder unhandled) {
        return materials(predicates(unhandled, DataComponents.CAN_BREAK));
    }

    public static Set<Material> getCanPlaceOn(DataComponentPatch.Builder unhandled) {
        return materials(predicates(unhandled, DataComponents.CAN_PLACE_ON));
    }

    public static Set<Namespaced> getDestroyableKeys(DataComponentPatch.Builder unhandled) {
        return namespaced(predicates(unhandled, DataComponents.CAN_BREAK));
    }

    public static Set<Namespaced> getPlaceableKeys(DataComponentPatch.Builder unhandled) {
        return namespaced(predicates(unhandled, DataComponents.CAN_PLACE_ON));
    }

    public static boolean hasDestroyableKeys(DataComponentPatch.Builder unhandled) {
        return predicate(unhandled, DataComponents.CAN_BREAK) != null;
    }

    public static boolean hasPlaceableKeys(DataComponentPatch.Builder unhandled) {
        return predicate(unhandled, DataComponents.CAN_PLACE_ON) != null;
    }

    public static void setCanDestroy(
            DataComponentPatch.Builder unhandled,
            Set<DataComponentType<?>> removed,
            Set<Material> materials
    ) {
        Preconditions.checkArgument(materials != null, "Cannot replace with null set!");
        write(unhandled, removed, DataComponents.CAN_BREAK, fromMaterials(materials));
    }

    public static void setCanPlaceOn(
            DataComponentPatch.Builder unhandled,
            Set<DataComponentType<?>> removed,
            Set<Material> materials
    ) {
        Preconditions.checkArgument(materials != null, "Cannot replace with null set!");
        write(unhandled, removed, DataComponents.CAN_PLACE_ON, fromMaterials(materials));
    }

    public static void setDestroyableKeys(
            DataComponentPatch.Builder unhandled,
            Set<DataComponentType<?>> removed,
            Collection<Namespaced> keys
    ) {
        write(unhandled, removed, DataComponents.CAN_BREAK, fromNamespaced(keys));
    }

    public static void setPlaceableKeys(
            DataComponentPatch.Builder unhandled,
            Set<DataComponentType<?>> removed,
            Collection<Namespaced> keys
    ) {
        write(unhandled, removed, DataComponents.CAN_PLACE_ON, fromNamespaced(keys));
    }

    public static BaseComponent[] displayNameComponent(Component displayName) {
        return displayName == null
            ? new BaseComponent[0]
            : ComponentSerializer.parse(CraftChatMessage.toJSON(displayName));
    }

    public static Component displayNameFromComponents(BaseComponent[] components) {
        return CraftChatMessage.fromJSON(ComponentSerializer.toString(components));
    }

    public static List<BaseComponent[]> loreComponents(List<Component> lore) {
        if (lore == null) {
            return null;
        }
        List<BaseComponent[]> components = new ArrayList<>(lore.size());
        for (Component line : lore) {
            components.add(ComponentSerializer.parse(CraftChatMessage.toJSON(line)));
        }
        return components;
    }

    public static List<Component> loreFromComponents(List<BaseComponent[]> lore) {
        Preconditions.checkArgument(
            lore == null || lore.size() <= ItemLore.MAX_LINES,
            "lore cannot have more than %s lines",
            ItemLore.MAX_LINES
        );
        if (lore == null) {
            return null;
        }
        List<Component> lines = new ArrayList<>(lore.size());
        for (BaseComponent[] line : lore) {
            lines.add(CraftChatMessage.fromJSON(ComponentSerializer.toString(line)));
        }
        return lines;
    }

    public static boolean hasDamageValue(int damage) {
        // CraftMetaItem stores damage as a primitive, so a zero value is treated as absent.
        return damage > 0;
    }

    private static AdventureModePredicate predicate(
            DataComponentPatch.Builder unhandled,
            DataComponentType<AdventureModePredicate> type
    ) {
        Optional<? extends AdventureModePredicate> value = unhandled.build().get(type);
        return value == null ? null : value.orElse(null);
    }

    private static List<BlockPredicate> predicates(
            DataComponentPatch.Builder unhandled,
            DataComponentType<AdventureModePredicate> type
    ) {
        AdventureModePredicate predicate = predicate(unhandled, type);
        if (predicate == null) {
            return List.of();
        }
        return ((AdventureModePredicateBridge) (Object) predicate).bridge$getPredicates();
    }

    private static void write(
            DataComponentPatch.Builder unhandled,
            Set<DataComponentType<?>> removed,
            DataComponentType<AdventureModePredicate> type,
            List<BlockPredicate> predicates
    ) {
        removed.remove(type);
        unhandled.set(type, new AdventureModePredicate(predicates, true));
    }

    private static Set<Material> materials(List<BlockPredicate> predicates) {
        Set<Material> materials = new HashSet<>();
        for (BlockPredicate predicate : predicates) {
            predicate.blocks().ifPresent(holders -> holders.forEach(holder ->
                materials.add(CraftBlockType.minecraftToBukkit(holder.value()))
            ));
        }
        return materials;
    }

    private static Set<Namespaced> namespaced(List<BlockPredicate> predicates) {
        Set<Namespaced> keys = new HashSet<>();
        for (BlockPredicate predicate : predicates) {
            if (predicate.blocks().isEmpty()) {
                continue;
            }
            HolderSet<Block> holders = predicate.blocks().get();
            if (holders instanceof HolderSet.Named<?> named) {
                ResourceLocation location = named.key().location();
                keys.add(new NamespacedTag(location.getNamespace(), location.getPath()));
            } else {
                holders.forEach(holder -> holder.unwrapKey().ifPresent(key ->
                    keys.add(CraftNamespacedKey.fromMinecraft(key.location()))
                ));
            }
        }
        return keys;
    }

    private static List<BlockPredicate> fromMaterials(Collection<Material> materials) {
        List<BlockPredicate> predicates = new ArrayList<>();
        for (Material material : materials) {
            predicates.add(BlockPredicate.Builder.block().of(CraftBlockType.bukkitToMinecraft(material)).build());
        }
        return predicates;
    }

    private static List<BlockPredicate> fromNamespaced(Collection<Namespaced> namespaced) {
        Preconditions.checkArgument(namespaced != null, "Cannot replace with null collection!");
        List<BlockPredicate> predicates = new ArrayList<>();
        for (Namespaced value : namespaced) {
            if (value instanceof NamespacedKey key) {
                Material material = Registry.MATERIAL.get(key);
                Preconditions.checkArgument(material != null, "Unknown material " + key);
                predicates.add(BlockPredicate.Builder.block().of(CraftBlockType.bukkitToMinecraft(material)).build());
            } else if (value instanceof NamespacedTag tag) {
                TagKey<Block> blockTag = TagKey.create(
                    Registries.BLOCK,
                    ResourceLocation.fromNamespaceAndPath(tag.getNamespace(), tag.getKey())
                );
                predicates.add(BlockPredicate.Builder.block().of(blockTag).build());
            } else {
                throw new IllegalArgumentException("Can only use NamespacedKey or NamespacedTag objects!");
            }
        }
        return predicates;
    }
}
