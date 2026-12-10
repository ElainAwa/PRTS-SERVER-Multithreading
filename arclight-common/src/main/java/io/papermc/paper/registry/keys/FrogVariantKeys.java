/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.keys;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class FrogVariantKeys {
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Frog.Variant> COLD = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Frog.Variant> TEMPERATE = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Frog.Variant> WARM = null;

    private FrogVariantKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
