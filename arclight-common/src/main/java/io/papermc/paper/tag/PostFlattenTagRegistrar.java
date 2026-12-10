/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PostFlattenTagRegistrar<T> extends io.papermc.paper.plugin.lifecycle.event.registrar.Registrar {

    public io.papermc.paper.registry.RegistryKey<T> registryKey();

    public java.util.Map<io.papermc.paper.registry.tag.TagKey<T>, java.util.Collection<io.papermc.paper.registry.TypedKey<T>>> getAllTags();

    public boolean hasTag(io.papermc.paper.registry.tag.TagKey<T> arg0);

    public java.util.Collection<io.papermc.paper.registry.TypedKey<T>> getTag(io.papermc.paper.registry.tag.TagKey<T> arg0);

    public void addToTag(io.papermc.paper.registry.tag.TagKey<T> arg0, java.util.Collection<io.papermc.paper.registry.TypedKey<T>> arg1);

    public void setTag(io.papermc.paper.registry.tag.TagKey<T> arg0, java.util.Collection<io.papermc.paper.registry.TypedKey<T>> arg1);
}
