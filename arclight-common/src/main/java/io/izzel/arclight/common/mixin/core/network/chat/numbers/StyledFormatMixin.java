/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.network.chat.numbers;

import io.izzel.arclight.common.bridge.core.network.chat.numbers.StyledFormatBridge;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.numbers.StyledFormat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(StyledFormat.class)
public abstract class StyledFormatMixin implements StyledFormatBridge {

    @Shadow
    @Final
    Style style;

    @Override
    public Style bridge$getStyle() {
        return this.style;
    }
}
