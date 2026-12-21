/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster.warden;

public interface WardenSpawnTrackerBridge {

    int bridge$getTicksSinceLastWarning();

    void bridge$setTicksSinceLastWarning(int ticks);

    int bridge$getCooldownTicks();

    void bridge$setCooldownTicks(int ticks);

    void bridge$increaseWarningLevel();
}
