/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface WritableRegistry<T, B extends io.papermc.paper.registry.RegistryBuilder<T>> {

    public void register(io.papermc.paper.registry.TypedKey<T> arg0, java.util.function.Consumer<? super B> arg1);
}
