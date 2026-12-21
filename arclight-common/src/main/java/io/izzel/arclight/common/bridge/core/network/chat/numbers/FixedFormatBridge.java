/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.network.chat.numbers;

import net.minecraft.network.chat.Component;

public interface FixedFormatBridge {

    default Component bridge$getValue() {
        throw new AssertionError();
    }
}
