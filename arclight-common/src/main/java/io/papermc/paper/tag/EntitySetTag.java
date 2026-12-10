/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntitySetTag extends io.papermc.paper.tag.BaseTag<org.bukkit.entity.EntityType, io.papermc.paper.tag.EntitySetTag> {

    public EntitySetTag(org.bukkit.NamespacedKey arg0, java.util.function.Predicate<org.bukkit.entity.EntityType> arg1) {
        super((java.lang.Class) null, (org.bukkit.NamespacedKey) null, (java.util.function.Predicate) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public EntitySetTag(org.bukkit.NamespacedKey arg0, org.bukkit.entity.EntityType... arg1) {
        super((java.lang.Class) null, (org.bukkit.NamespacedKey) null, (java.util.function.Predicate) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public EntitySetTag(org.bukkit.NamespacedKey arg0, java.util.Collection<org.bukkit.entity.EntityType> arg1) {
        super((java.lang.Class) null, (org.bukkit.NamespacedKey) null, (java.util.function.Predicate) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public EntitySetTag(org.bukkit.NamespacedKey arg0, java.util.Collection<org.bukkit.entity.EntityType> arg1, java.util.function.Predicate<org.bukkit.entity.EntityType>... arg2) {
        super((java.lang.Class) null, (org.bukkit.NamespacedKey) null, (java.util.function.Predicate) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected java.util.Set<org.bukkit.entity.EntityType> getAllPossibleValues() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected java.lang.String getName(org.bukkit.entity.EntityType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
