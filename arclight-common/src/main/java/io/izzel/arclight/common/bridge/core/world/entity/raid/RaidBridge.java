package io.izzel.arclight.common.bridge.core.world.entity.raid;

import java.util.Collection;
import net.minecraft.world.entity.raid.Raider;

public interface RaidBridge {

    Collection<Raider> bridge$getRaiders();

    default net.minecraft.server.level.ServerBossEvent bridge$getBossEvent() {
        return null;
    }
}
