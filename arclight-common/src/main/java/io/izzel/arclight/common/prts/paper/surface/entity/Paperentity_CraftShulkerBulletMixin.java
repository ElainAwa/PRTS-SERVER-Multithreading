/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.v.entity.CraftShulkerBullet;
import org.bukkit.util.Vector;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftShulkerBullet.class, remap = false)
public abstract class Paperentity_CraftShulkerBulletMixin {

    private CraftShulkerBullet self() {
        return (CraftShulkerBullet) (Object) this;
    }

    public BlockFace getCurrentMovementDirection() {
        return PaperEntityMiscHelpers.ShulkerBullets.getCurrentMovementDirection(this.self());
    }

    public int getFlightSteps() {
        return PaperEntityMiscHelpers.ShulkerBullets.getFlightSteps(this.self());
    }

    public Vector getTargetDelta() {
        return PaperEntityMiscHelpers.ShulkerBullets.getTargetDelta(this.self());
    }

    public void setCurrentMovementDirection(BlockFace arg0) {
        PaperEntityMiscHelpers.ShulkerBullets.setCurrentMovementDirection(this.self(), arg0);
    }

    public void setFlightSteps(int arg0) {
        PaperEntityMiscHelpers.ShulkerBullets.setFlightSteps(this.self(), arg0);
    }

    public void setTargetDelta(Vector arg0) {
        PaperEntityMiscHelpers.ShulkerBullets.setTargetDelta(this.self(), arg0);
    }
}
