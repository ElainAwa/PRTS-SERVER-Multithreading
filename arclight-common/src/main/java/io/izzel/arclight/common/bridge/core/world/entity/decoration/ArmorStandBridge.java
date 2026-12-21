/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.decoration;

import net.minecraft.world.entity.EquipmentSlot;

public interface ArmorStandBridge {

    boolean bridge$canMove();

    void bridge$setCanMove(boolean move);

    boolean bridge$canTick();

    void bridge$setCanTick(boolean tick);

    int bridge$getDisabledSlots();

    void bridge$setDisabledSlots(int disabledSlots);

    boolean bridge$isSlotDisabled(EquipmentSlot slot);
}
