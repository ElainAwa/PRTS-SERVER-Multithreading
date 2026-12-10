/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.persistence;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PersistentDataViewHolder {

    public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer();
}
