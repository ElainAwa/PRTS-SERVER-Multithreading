/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.CampfireBlockEntityBridge;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;

public final class PaperCampfires {

    private PaperCampfires() {
    }

    public static boolean isCookingDisabled(CampfireBlockEntity snapshot, int index) {
        checkIndex(index);
        return bridge(snapshot).bridge$isCookingDisabled(index);
    }

    public static boolean setCookingDisabled(CampfireBlockEntity snapshot, int index, boolean disabled) {
        checkIndex(index);
        return bridge(snapshot).bridge$setCookingDisabled(index, disabled);
    }

    public static void setAllCookingDisabled(CampfireBlockEntity snapshot, boolean disabled) {
        for (int index = 0; index < 4; index++) {
            bridge(snapshot).bridge$setCookingDisabled(index, disabled);
        }
    }

    private static CampfireBlockEntityBridge bridge(CampfireBlockEntity snapshot) {
        return (CampfireBlockEntityBridge) snapshot;
    }

    private static void checkIndex(int index) {
        Preconditions.checkArgument(index >= 0 && index < 4, "Slot index must be between 0 (incl) to 3 (incl)");
    }
}
