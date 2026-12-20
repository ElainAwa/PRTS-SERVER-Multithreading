/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftEnderSignal;
import org.bukkit.craftbukkit.v.util.CraftLocation;

public final class PaperEnderSignals {

    private PaperEnderSignals() {
    }

    public static void setTargetLocation(CraftEnderSignal signal, Location location, boolean update) {
        Preconditions.checkArgument(location != null, "Location cannot be null");
        Preconditions.checkArgument(
            signal.getWorld().equals(location.getWorld()),
            "Cannot target EnderSignal across worlds"
        );
        BlockPos pos = CraftLocation.toBlockPosition(location);
        EyeOfEnder handle = signal.getHandle();
        if (update) {
            handle.signalTo(pos);
            return;
        }
        // Vanilla signalTo always resets life and the drop flag; keep those when only the target should change.
        double dx = pos.getX() - handle.getX();
        double dz = pos.getZ() - handle.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance > 12.0D) {
            handle.tx = handle.getX() + dx / distance * 12.0D;
            handle.tz = handle.getZ() + dz / distance * 12.0D;
            handle.ty = handle.getY() + 8.0D;
        } else {
            handle.tx = pos.getX();
            handle.ty = pos.getY();
            handle.tz = pos.getZ();
        }
    }
}
