/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.npc.Villager;

/** Which entity types the owner phase may take over: every villager, plus the exact passive types
 * named by their own default-off gates. The predicate is the single place a later type slice
 * extends, so selection and body admission cannot drift apart. */
public final class OwnerTypeAdmission {

    /** Default-off gates for the non-villager slices; each exact type is named. */
    public static final String COW_PROPERTY = "arclight.prts.ownerCow";
    public static final String SHEEP_PROPERTY = "arclight.prts.ownerSheep";

    private OwnerTypeAdmission() {
    }

    public static boolean cowEnabled() {
        return Boolean.getBoolean(COW_PROPERTY);
    }

    public static boolean sheepEnabled() {
        return Boolean.getBoolean(SHEEP_PROPERTY);
    }

    public static boolean admits(Entity entity) {
        if (entity instanceof Villager) {
            return true;
        }
        if (entity == null) {
            return false;
        }
        // Exact types only: a variant or subclass carries state the slice has not validated.
        return (cowEnabled() && entity.getClass() == Cow.class)
            || (sheepEnabled() && entity.getClass() == Sheep.class);
    }
}
