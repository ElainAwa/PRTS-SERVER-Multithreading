/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.scheduler.BukkitScheduler.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.scheduler.BukkitScheduler.class, remap = false)
public interface PaperBukkitSchedulerApiMixin {

    public default java.util.concurrent.Executor getMainThreadExecutor(org.bukkit.plugin.Plugin arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
