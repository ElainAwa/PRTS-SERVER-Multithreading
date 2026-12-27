/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.sophisticated;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Immediately discards ItemEntity instances emptied by SophisticatedCore MagnetUpgradeWrapper so
 * chunks in BLOCK_TICKING status never accumulate unticked empty-stack ghost item entities. */
@LoadIfMod(modid = "sophisticatedcore", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.upgrades.magnet.MagnetUpgradeWrapper", remap = false)
public abstract class PrtsSophisticatedMagnetDiscardMixin {

    @Inject(
        method = "tryToInsertItem(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
        at = @At("RETURN"),
        remap = false)
    private void prts$discardEmptiedItemEntity(
        Player player, ItemEntity itemEntity, CallbackInfoReturnable<Boolean> cir) {
        if (itemEntity != null && itemEntity.isAlive() && itemEntity.getItem().isEmpty()) {
            itemEntity.discard();
        }
    }
}
