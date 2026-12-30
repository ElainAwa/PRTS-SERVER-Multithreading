/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Iterator;

/**
 * Replaces Sable's synchronized, thread-ID-leaking, non-reentrant VoxelShape.sable$allBoxes
 * iterator with a lock-free cached array of immutable BoundingBox3d instances and a lightweight
 * re-entrant array iterator allocated outside the mixin package.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Mixin(value = VoxelShape.class, priority = 1500)
public abstract class PrtsSableVoxelShapeMixin {

    @Shadow
    public abstract void forAllBoxes(Shapes.DoubleLineConsumer action);

    @Unique
    private volatile Object[] prts$cachedSableBoxes;

    @Inject(method = "sable$allBoxes", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$lockFreeAllBoxes(CallbackInfoReturnable<Iterator<?>> cir) {
        Object[] boxes = this.prts$cachedSableBoxes;
        if (boxes == null) {
            boxes = prts$buildBoxCache();
            if (boxes == null) {
                return;
            }
            this.prts$cachedSableBoxes = boxes;
        }
        cir.setReturnValue(PrtsSableBridge.arrayIterator(boxes));
    }

    @Unique
    private Object[] prts$buildBoxCache() {
        if (!PrtsSableBridge.isAvailable()) {
            return null;
        }
        ArrayList<Object> list = new ArrayList<>(2);
        boolean[] failed = new boolean[1];
        this.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> {
            if (failed[0]) {
                return;
            }
            Object box = PrtsSableBridge.newBoundingBox3d(minX, minY, minZ, maxX, maxY, maxZ);
            if (box == null) {
                failed[0] = true;
            } else {
                list.add(box);
            }
        });
        return failed[0] ? null : list.toArray();
    }
}
