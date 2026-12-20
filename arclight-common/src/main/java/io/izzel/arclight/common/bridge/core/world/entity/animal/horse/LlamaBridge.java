/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal.horse;

import net.minecraft.world.entity.animal.horse.Llama;

public interface LlamaBridge {

    default Llama bridge$getCaravanTail() {
        return null;
    }
}
