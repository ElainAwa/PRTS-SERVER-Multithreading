/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.prts.papersupport.PaperBeacons;
import net.kyori.adventure.text.Component;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.bukkit.craftbukkit.v.block.CraftBeacon;
import org.bukkit.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collection;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBeacon.class, remap = false)
public abstract class Paperblock_CraftBeaconMixin {

    private CraftBeacon self() {
        return (CraftBeacon) (Object) this;
    }

    private BeaconBlockEntity snapshot() {
        return (BeaconBlockEntity) ((CraftBlockEntityStateBridge) (Object) this.self()).bridge$getSnapshot();
    }

    public Component customName() {
        return PaperBeacons.customName(this.snapshot());
    }

    public void customName(Component arg0) {
        PaperBeacons.customName(this.snapshot(), arg0);
    }

    public double getEffectRange() {
        return PaperBeacons.getEffectRange(this.snapshot());
    }

    public Collection<LivingEntity> getEntitiesInRange() {
        return PaperBeacons.getEntitiesInRange(this.self());
    }

    public void resetEffectRange() {
        PaperBeacons.resetEffectRange(this.snapshot());
    }

    public void setEffectRange(double arg0) {
        PaperBeacons.setEffectRange(this.snapshot(), arg0);
    }
}
