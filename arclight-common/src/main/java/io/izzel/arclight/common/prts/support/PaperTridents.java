/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.ThrownTridentBridge;
import org.bukkit.craftbukkit.v.entity.CraftTrident;

public final class PaperTridents {

    private PaperTridents() {
    }

    public static boolean hasGlint(CraftTrident trident) {
        return ((ThrownTridentBridge) trident.getHandle()).bridge$isFoil();
    }

    public static void setGlint(CraftTrident trident, boolean glint) {
        ((ThrownTridentBridge) trident.getHandle()).bridge$setFoil(glint);
    }

    public static int getLoyaltyLevel(CraftTrident trident) {
        return ((ThrownTridentBridge) trident.getHandle()).bridge$getLoyalty();
    }

    public static void setLoyaltyLevel(CraftTrident trident, int loyaltyLevel) {
        Preconditions.checkArgument(loyaltyLevel >= 0 && loyaltyLevel <= 127,
            "The loyalty level has to be between 0 and 127");
        ((ThrownTridentBridge) trident.getHandle()).bridge$setLoyalty((byte) loyaltyLevel);
    }

    public static boolean hasDealtDamage(CraftTrident trident) {
        return ((ThrownTridentBridge) trident.getHandle()).bridge$hasDealtDamage();
    }

    public static void setHasDealtDamage(CraftTrident trident, boolean hasDealtDamage) {
        ((ThrownTridentBridge) trident.getHandle()).bridge$setHasDealtDamage(hasDealtDamage);
    }
}
