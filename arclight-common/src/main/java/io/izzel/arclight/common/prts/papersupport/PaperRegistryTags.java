/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.tag.Tag;
import io.papermc.paper.registry.tag.TagKey;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class PaperRegistryTags {

    private PaperRegistryTags() {
    }

    public static <A extends Keyed, M> boolean hasTag(Registry<M> registry, TagKey<A> key) {
        return registry.getTag(nmsKey(registry, key)).isPresent();
    }

    public static <A extends Keyed, M> Tag<A> getTag(Registry<M> registry, TagKey<A> key) {
        HolderSet.Named<M> named = registry.getTag(nmsKey(registry, key)).orElseThrow();
        return new HandleTag<>(key, named);
    }

    private static <A extends Keyed, M> net.minecraft.tags.TagKey<M> nmsKey(Registry<M> registry, TagKey<A> key) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(key.key().namespace(), key.key().value());
        return net.minecraft.tags.TagKey.create(registry.key(), id);
    }

    private record HandleTag<A extends Keyed, M>(TagKey<A> tagKey, HolderSet.Named<M> named) implements Tag<A> {

        @Override
        public Collection<TypedKey<A>> values() {
            List<TypedKey<A>> values = new ArrayList<>(this.named.size());
            for (Holder<M> holder : this.named) {
                values.add(TypedKey.create(
                    this.tagKey.registryKey(),
                    CraftNamespacedKey.fromMinecraft(((Holder.Reference<?>) holder).key().location())
                ));
            }
            return List.copyOf(values);
        }

        @Override
        public RegistryKey<A> registryKey() {
            return this.tagKey.registryKey();
        }

        @Override
        public boolean contains(TypedKey<A> valueKey) {
            for (Holder<M> holder : this.named) {
                NamespacedKey namespaced = CraftNamespacedKey.fromMinecraft(
                    ((Holder.Reference<?>) holder).key().location()
                );
                if (TypedKey.create(this.tagKey.registryKey(), namespaced).equals(valueKey)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public Collection<A> resolve(org.bukkit.Registry<A> registry) {
            List<A> values = new ArrayList<>(this.named.size());
            for (Holder<M> holder : this.named) {
                values.add(registry.getOrThrow(CraftNamespacedKey.fromMinecraft(
                    ((Holder.Reference<?>) holder).key().location()
                )));
            }
            return List.copyOf(values);
        }
    }
}
