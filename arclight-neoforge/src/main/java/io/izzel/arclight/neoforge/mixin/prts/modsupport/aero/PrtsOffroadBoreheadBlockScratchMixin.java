/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.core.BlockPos;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Redirects BoreheadBearingBlock.TEMP_POSITIONS to a ThreadLocal ObjectList. */
@LoadIfMod(modid = "offroad", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.offroad.content.blocks.borehead_bearing.BoreheadBearingBlock", remap = false)
public abstract class PrtsOffroadBoreheadBlockScratchMixin {

    @Unique
    private static final ThreadLocal<ObjectList<BlockPos>> PRTS_POSITIONS =
        ThreadLocal.withInitial(ObjectArrayList::new);

    @WrapOperation(method = "lambda$static$0", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/offroad/content/blocks/borehead_bearing/BoreheadBearingBlock;TEMP_POSITIONS:Lit/unimi/dsi/fastutil/objects/ObjectList;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private static ObjectList<BlockPos> prts$tlTempPositions(Operation<ObjectList<BlockPos>> original) {
        return PRTS_POSITIONS.get();
    }
}
