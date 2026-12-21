/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.core.world.entity.ExperienceOrbBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;
import org.bukkit.entity.ExperienceOrb.SpawnReason;

import java.util.ArrayDeque;
import java.util.UUID;

public final class PaperExperienceOrbSpawns {

    private static final ThreadLocal<ArrayDeque<Spawn>> PENDING = ThreadLocal.withInitial(ArrayDeque::new);

    private PaperExperienceOrbSpawns() {
    }

    public static void push(SpawnReason reason, Entity trigger, Entity source) {
        PENDING.get().push(new Spawn(reason, uuid(trigger), uuid(source)));
    }

    public static void pop() {
        ArrayDeque<Spawn> stack = PENDING.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
        if (stack.isEmpty()) {
            PENDING.remove();
        }
    }

    public static boolean hasPending() {
        return !PENDING.get().isEmpty();
    }

    public static void apply(ExperienceOrb orb) {
        ArrayDeque<Spawn> stack = PENDING.get();
        if (stack.isEmpty()) {
            return;
        }
        Spawn spawn = stack.peek();
        ExperienceOrbBridge bridge = (ExperienceOrbBridge) orb;
        bridge.bridge$setSpawnReason(spawn.reason);
        bridge.bridge$setTriggerEntityId(spawn.trigger);
        bridge.bridge$setSourceEntityId(spawn.source);
    }

    public static void award(
            ServerLevel level,
            Vec3 pos,
            int amount,
            SpawnReason reason,
            Entity trigger,
            Entity source
    ) {
        push(reason, trigger, source);
        try {
            ExperienceOrb.award(level, pos, amount);
        } finally {
            pop();
        }
    }

    private static UUID uuid(Entity entity) {
        return entity == null ? null : entity.getUUID();
    }

    private record Spawn(SpawnReason reason, UUID trigger, UUID source) {
    }
}
