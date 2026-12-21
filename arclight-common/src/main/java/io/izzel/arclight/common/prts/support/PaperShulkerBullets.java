/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.ShulkerBulletBridge;
import net.minecraft.core.Direction;
import org.bukkit.block.BlockFace;
import org.bukkit.craftbukkit.v.block.CraftBlock;
import org.bukkit.craftbukkit.v.entity.CraftShulkerBullet;
import org.bukkit.util.Vector;

public final class PaperShulkerBullets {

    private PaperShulkerBullets() {
    }

    public static Vector getTargetDelta(CraftShulkerBullet bullet) {
        ShulkerBulletBridge bridge = (ShulkerBulletBridge) bullet.getHandle();
        return new Vector(bridge.bridge$getTargetDeltaX(), bridge.bridge$getTargetDeltaY(),
            bridge.bridge$getTargetDeltaZ());
    }

    public static void setTargetDelta(CraftShulkerBullet bullet, Vector vector) {
        ShulkerBulletBridge bridge = (ShulkerBulletBridge) bullet.getHandle();
        bridge.bridge$setTargetDelta(vector.getX(), vector.getY(), vector.getZ());
    }

    public static BlockFace getCurrentMovementDirection(CraftShulkerBullet bullet) {
        Direction direction = ((ShulkerBulletBridge) bullet.getHandle()).bridge$getCurrentMoveDirection();
        return direction == null ? null : CraftBlock.notchToBlockFace(direction);
    }

    public static void setCurrentMovementDirection(CraftShulkerBullet bullet, BlockFace movementDirection) {
        ShulkerBulletBridge bridge = (ShulkerBulletBridge) bullet.getHandle();
        bridge.bridge$setCurrentMoveDirection(CraftBlock.blockFaceToNotch(movementDirection));
    }

    public static int getFlightSteps(CraftShulkerBullet bullet) {
        return ((ShulkerBulletBridge) bullet.getHandle()).bridge$getFlightSteps();
    }

    public static void setFlightSteps(CraftShulkerBullet bullet, int steps) {
        ((ShulkerBulletBridge) bullet.getHandle()).bridge$setFlightSteps(steps);
    }
}
