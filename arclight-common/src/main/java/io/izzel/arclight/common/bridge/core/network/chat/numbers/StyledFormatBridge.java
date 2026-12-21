/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.network.chat.numbers;

import net.minecraft.network.chat.Style;

public interface StyledFormatBridge {

    default Style bridge$getStyle() {
        throw new AssertionError();
    }
}
