/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.SculkSensorBlockEntityBridge;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;

import java.util.Map;
import java.util.WeakHashMap;

public final class PaperSculkSensors {

    private static final Map<VibrationSystem.User, SculkSensorBlockEntity> OWNERS = new WeakHashMap<>();

    private PaperSculkSensors() {
    }

    public static synchronized void bind(SculkSensorBlockEntity sensor) {
        OWNERS.put(sensor.getVibrationUser(), sensor);
    }

    public static synchronized Integer rangeOverride(VibrationSystem.User user) {
        SculkSensorBlockEntity sensor = OWNERS.get(user);
        return sensor == null ? null : ((SculkSensorBlockEntityBridge) sensor).bridge$getRangeOverride();
    }

    public static int getListenerRange(SculkSensorBlockEntity snapshot) {
        return snapshot.getListener().getListenerRadius();
    }

    public static void setListenerRange(SculkSensorBlockEntity snapshot, int range) {
        Preconditions.checkArgument(range > 0, "Vibration listener range must be greater than 0");
        ((SculkSensorBlockEntityBridge) snapshot).bridge$setRangeOverride(range);
    }
}
