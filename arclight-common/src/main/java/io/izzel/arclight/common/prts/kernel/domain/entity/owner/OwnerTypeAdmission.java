/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.entity.Entity;

/** Delegates owner-phase type admission to {@link EntityAdmissionPolicy}. */
public final class OwnerTypeAdmission {

    public static final String COW_PROPERTY = "arclight.prts.ownerCow";
    public static final String SHEEP_PROPERTY = "arclight.prts.ownerSheep";

    private OwnerTypeAdmission() {
    }

    public static boolean cowEnabled() {
        return EntityAdmissionPolicy.tier1Enabled() || Boolean.getBoolean(COW_PROPERTY);
    }

    public static boolean sheepEnabled() {
        return EntityAdmissionPolicy.tier1Enabled() || Boolean.getBoolean(SHEEP_PROPERTY);
    }

    public static boolean admits(Entity entity) {
        return EntityAdmissionPolicy.admits(entity);
    }
}
