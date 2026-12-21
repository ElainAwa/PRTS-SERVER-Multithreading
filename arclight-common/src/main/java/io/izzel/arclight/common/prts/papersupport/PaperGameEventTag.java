/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.gameevent.GameEvent;
import org.bukkit.craftbukkit.v.CraftGameEvent;
import org.bukkit.craftbukkit.v.tag.CraftTag;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Bukkit view of a vanilla game-event tag.
 */
public final class PaperGameEventTag extends CraftTag<GameEvent, org.bukkit.GameEvent> {

    public PaperGameEventTag(Registry<GameEvent> registry, TagKey<GameEvent> tag) {
        super(registry, tag);
    }

    @Override
    public boolean isTagged(org.bukkit.GameEvent event) {
        GameEvent handle = CraftGameEvent.bukkitToMinecraft(event);
        return handle != null && BuiltInRegistries.GAME_EVENT.wrapAsHolder(handle).is(this.tag);
    }

    @Override
    public Set<org.bukkit.GameEvent> getValues() {
        return this.getHandle().stream()
            .map(Holder::value)
            .map(CraftGameEvent::minecraftToBukkit)
            .collect(Collectors.toUnmodifiableSet());
    }
}
