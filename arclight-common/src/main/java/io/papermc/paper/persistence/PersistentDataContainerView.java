/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.persistence;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PersistentDataContainerView {

    public <P, C> boolean has(org.bukkit.NamespacedKey arg0, org.bukkit.persistence.PersistentDataType<P, C> arg1);

    public boolean has(org.bukkit.NamespacedKey arg0);

    public <P, C> C get(org.bukkit.NamespacedKey arg0, org.bukkit.persistence.PersistentDataType<P, C> arg1);

    public <P, C> C getOrDefault(org.bukkit.NamespacedKey arg0, org.bukkit.persistence.PersistentDataType<P, C> arg1, C arg2);

    public java.util.Set<org.bukkit.NamespacedKey> getKeys();

    public boolean isEmpty();

    public void copyTo(org.bukkit.persistence.PersistentDataContainer arg0, boolean arg1);

    public org.bukkit.persistence.PersistentDataAdapterContext getAdapterContext();

    public byte[] serializeToBytes() throws java.io.IOException;
}
