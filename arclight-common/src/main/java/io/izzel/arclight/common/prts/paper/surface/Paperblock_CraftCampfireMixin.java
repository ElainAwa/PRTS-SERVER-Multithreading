/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.prts.support.PaperCampfires;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftCampfire.class, remap = false)
public abstract class Paperblock_CraftCampfireMixin {

    private CampfireBlockEntity snapshot() {
        return (CampfireBlockEntity) ((CraftBlockEntityStateBridge) (Object) this).bridge$getSnapshot();
    }

    public boolean isCookingDisabled(int arg0) {
        return PaperCampfires.isCookingDisabled(this.snapshot(), arg0);
    }

    public void startCooking() {
        PaperCampfires.setAllCookingDisabled(this.snapshot(), false);
    }

    public boolean startCooking(int arg0) {
        return PaperCampfires.setCookingDisabled(this.snapshot(), arg0, false);
    }

    public void stopCooking() {
        PaperCampfires.setAllCookingDisabled(this.snapshot(), true);
    }

    public boolean stopCooking(int arg0) {
        return PaperCampfires.setCookingDisabled(this.snapshot(), arg0, true);
    }
}
