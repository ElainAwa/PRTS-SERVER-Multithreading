/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.ai.gossip;

import io.izzel.arclight.common.bridge.core.world.entity.ai.gossip.GossipContainerBridge;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.entity.ai.gossip.GossipContainer;
import net.minecraft.world.entity.ai.gossip.GossipType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Mixin(GossipContainer.class)
public abstract class GossipContainerMixin implements GossipContainerBridge {

    @Shadow
    private Map gossips;

    private Object arclight$getOrCreate(UUID uuid) {
        try {
            // EntityGossips is package-private, so the UUID factory is found by signature after remap.
            for (Method method : GossipContainer.class.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == UUID.class
                    && method.getReturnType() != void.class) {
                    method.setAccessible(true);
                    return method.invoke(this, uuid);
                }
            }
            throw new NoSuchMethodException("getOrCreate");
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Villager gossip factory is unavailable", ex);
        }
    }

    @Override
    public Map<UUID, Map<GossipType, Integer>> bridge$getGossipEntries() {
        Map<UUID, Map<GossipType, Integer>> entries = new LinkedHashMap<>();
        this.gossips.forEach((uuid, value) -> {
            Map<GossipType, Integer> mapped = new EnumMap<>(GossipType.class);
            Object2IntMap<GossipType> gossipEntries =
                ((GossipContainer_EntityGossipsAccessor) value).arclight$getEntries();
            for (Object2IntMap.Entry<GossipType> entry : gossipEntries.object2IntEntrySet()) {
                mapped.put(entry.getKey(), entry.getIntValue());
            }
            entries.put((UUID) uuid, mapped);
        });
        return entries;
    }

    @Override
    public void bridge$ensureGossip(UUID uuid) {
        this.arclight$getOrCreate(uuid);
    }

    @Override
    public void bridge$setGossip(UUID uuid, GossipType type, int value) {
        Object gossips = this.arclight$getOrCreate(uuid);
        Object2IntMap<GossipType> entries = ((GossipContainer_EntityGossipsAccessor) gossips).arclight$getEntries();
        if (value == 0) {
            entries.removeInt(type);
        } else {
            entries.put(type, value);
        }
    }

    @Override
    public void bridge$clearGossips() {
        this.gossips.clear();
    }
}
