/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.animal;

import io.izzel.arclight.common.prts.papersupport.PaperExperienceOrbSpawns;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.animal.Animal;
import org.bukkit.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.entity.animal.Turtle$TurtleBreedGoal")
public abstract class Turtle_BreedGoalMixin extends BreedGoal {

    public Turtle_BreedGoalMixin(Animal animal, double speedModifier) {
        super(animal, speedModifier);
    }

    @Inject(method = "breed", at = @At("HEAD"))
    private void arclight$breedExperience(CallbackInfo ci) {
        ServerPlayer loveCause = this.animal.getLoveCause();
        if (loveCause == null && this.partner != null) {
            loveCause = this.partner.getLoveCause();
        }
        PaperExperienceOrbSpawns.push(ExperienceOrb.SpawnReason.BREED, loveCause, null);
    }

    @Inject(method = "breed", at = @At("RETURN"))
    private void arclight$breedExperienceDone(CallbackInfo ci) {
        PaperExperienceOrbSpawns.pop();
    }
}
