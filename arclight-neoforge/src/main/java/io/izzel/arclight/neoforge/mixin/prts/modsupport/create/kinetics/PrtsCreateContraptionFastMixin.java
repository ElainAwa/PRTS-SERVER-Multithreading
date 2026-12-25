/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast-paths server-side ContraptionCollider.collideEntities when zero alive entities occupy the
 * contraption's collision envelope, avoiding CollisionList and getEntitiesOfClass allocations. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.ContraptionCollider", remap = false)
public abstract class PrtsCreateContraptionFastMixin {

    @Inject(
        method = "collideEntities(Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$skipEmptyServerContraptionEnvelope(@Coerce Entity contraptionEntity,
                                                                CallbackInfo ci) {
        if (contraptionEntity == null) {
            return;
        }
        Level level = contraptionEntity.level();
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        AABB bounds = contraptionEntity.getBoundingBox();
        if (bounds == null) {
            return;
        }
        AABB envelope = bounds.inflate(2.0D).expandTowards(0.0D, 32.0D, 0.0D);
        boolean[] found = new boolean[1];
        serverLevel.getEntities().get(EntityTypeTest.forClass(Entity.class), envelope, entity -> {
            if (entity != contraptionEntity && entity.isAlive()) {
                found[0] = true;
                return AbortableIterationConsumer.Continuation.ABORT;
            }
            return AbortableIterationConsumer.Continuation.CONTINUE;
        });
        if (!found[0]) {
            ci.cancel();
        }
    }
}
