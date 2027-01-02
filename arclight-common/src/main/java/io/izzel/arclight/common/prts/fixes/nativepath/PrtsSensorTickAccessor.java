/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.nativepath;

import net.minecraft.world.entity.ai.sensing.Sensor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reads and adjusts one sensor's tick cadence for read-only sensor pre-ticking. */
@Mixin(Sensor.class)
public interface PrtsSensorTickAccessor {

    @Accessor("timeToTick")
    long prts$timeToTick();

    @Accessor("timeToTick")
    void prts$setTimeToTick(long value);

    @Accessor("scanRate")
    int prts$scanRate();
}