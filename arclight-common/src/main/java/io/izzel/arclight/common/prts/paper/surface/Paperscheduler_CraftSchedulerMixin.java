/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperSimpleApis;
import org.bukkit.craftbukkit.v.scheduler.CraftScheduler;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.scheduler.CraftScheduler.class, remap = false)
public abstract class Paperscheduler_CraftSchedulerMixin {

    public java.util.concurrent.Executor getMainThreadExecutor(org.bukkit.plugin.Plugin arg0) {
        return PaperSimpleApis.mainThreadExecutor((CraftScheduler) (Object) this, arg0);
    }
}
