/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperShulkerBullets;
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
        return PaperShulkerBullets.getCurrentMovementDirection(this.self());
    }

    public int getFlightSteps() {
        return PaperShulkerBullets.getFlightSteps(this.self());
    }

    public Vector getTargetDelta() {
        return PaperShulkerBullets.getTargetDelta(this.self());
    }

    public void setCurrentMovementDirection(BlockFace arg0) {
        PaperShulkerBullets.setCurrentMovementDirection(this.self(), arg0);
    }

    public void setFlightSteps(int arg0) {
        PaperShulkerBullets.setFlightSteps(this.self(), arg0);
    }

    public void setTargetDelta(Vector arg0) {
        PaperShulkerBullets.setTargetDelta(this.self(), arg0);
    }
}
