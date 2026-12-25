/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.reflect.Field;

/** Ensures FTBUltimine.blockBroken always clears isBreakingBlock and tempBlockDropsList on
 * abrupt exception exit so one failing block break never disables ultimine or swallows all server
 * block drops permanently. */
@LoadIfMod(modid = "ftbultimine", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbultimine.FTBUltimine", remap = false)
public abstract class PrtsFtbUltimineGuardMixin {

    @Shadow(remap = false)
    private boolean isBreakingBlock;

    @Shadow(remap = false)
    private int tempBlockDroppedXp;

    @Unique
    private static volatile Field prts$tempDropsField;

    @Unique
    private static void prts$clearTempDrops(Object instance) {
        try {
            Field f = prts$tempDropsField;
            if (f == null) {
                f = instance.getClass().getDeclaredField("tempBlockDropsList");
                f.setAccessible(true);
                prts$tempDropsField = f;
            }
            f.set(instance, null);
        } catch (Throwable ignored) {
        }
    }

    @Coerce
    @WrapMethod(method = "blockBroken", remap = false)
    private Object prts$guardBlockBroken(@Coerce Object level, @Coerce Object pos,
                                         @Coerce Object state, @Coerce Object player,
                                         @Coerce Object xp, Operation<Object> original) {
        boolean wasBreaking = this.isBreakingBlock;
        try {
            return original.call(level, pos, state, player, xp);
        } finally {
            if (!wasBreaking && this.isBreakingBlock) {
                this.isBreakingBlock = false;
                this.tempBlockDroppedXp = 0;
                prts$clearTempDrops(this);
            }
        }
    }
}
