/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.network.chat.numbers;

import io.izzel.arclight.common.bridge.core.network.chat.numbers.FixedFormatBridge;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.FixedFormat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(FixedFormat.class)
public abstract class FixedFormatMixin implements FixedFormatBridge {

    @Shadow
    @Final
    Component value;

    @Override
    public Component bridge$getValue() {
        return this.value;
    }
}
