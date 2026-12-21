/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperKeyedApis;
import org.bukkit.craftbukkit.v.CraftGameEvent;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.GameEvent.class, remap = false)
public abstract class PaperGameEventMixin {

    private CraftGameEvent self() {
        return (CraftGameEvent) (Object) this;
    }

    public int getRange() {
        return PaperKeyedApis.gameEventRange(this.self());
    }

    public int getVibrationLevel() {
        return PaperKeyedApis.gameEventVibrationLevel(this.self());
    }
}
