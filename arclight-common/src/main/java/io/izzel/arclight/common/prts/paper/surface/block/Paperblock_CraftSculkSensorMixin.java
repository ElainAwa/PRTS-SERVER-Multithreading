/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import org.bukkit.craftbukkit.v.block.CraftSculkSensor;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftSculkSensor.class, remap = false)
public abstract class Paperblock_CraftSculkSensorMixin {

    private CraftSculkSensor<?> self() {
        return (CraftSculkSensor<?>) (Object) this;
    }

    public int getListenerRange() {
        return PaperBlockHelpers.SculkSensors.getListenerRange(this.snapshot());
    }

    public void setListenerRange(int arg0) {
        PaperBlockHelpers.SculkSensors.setListenerRange(this.snapshot(), arg0);
    }

    private SculkSensorBlockEntity snapshot() {
        return (SculkSensorBlockEntity) ((CraftBlockEntityStateBridge) (Object) this.self()).bridge$getSnapshot();
    }
}
