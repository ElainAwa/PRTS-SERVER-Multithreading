/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperExperienceOrbSpawns;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.bukkit.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.inventory.GrindstoneMenu$4")
public abstract class GrindstoneResultSlotMixin {

    @Inject(method = "onTake", at = @At("HEAD"))
    private void arclight$grindstoneExperience(Player player, ItemStack stack, CallbackInfo ci) {
        PaperExperienceOrbSpawns.push(ExperienceOrb.SpawnReason.GRINDSTONE, player, null);
    }

    @Inject(method = "onTake", at = @At("RETURN"))
    private void arclight$grindstoneExperienceDone(Player player, ItemStack stack, CallbackInfo ci) {
        PaperExperienceOrbSpawns.pop();
    }
}
