/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.papermc.paper.tag.BaseTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BaseTag.class, remap = false)
public abstract class PaperBaseTagMixin {

    /** Behaviour: allows modded materials and entities to expand suffix/prefix BaseTags beyond
     * vanilla hard-coded element counts so MaterialTags.<clinit> succeeds on modded servers. */
    @Inject(method = "ensureSize", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$allowModdedTagExpansion(String label, int size,
                                              CallbackInfoReturnable<BaseTag<?, ?>> cir) {
        cir.setReturnValue((BaseTag<?, ?>) (Object) this);
    }
}
