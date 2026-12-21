/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.core.advancements.AdvancementHolderBridge;
import net.kyori.adventure.text.Component;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerAdvancementManager;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.advancement.CraftAdvancement;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

public final class PaperAdvancements {

    private PaperAdvancements() {
    }

    public static Component displayName(CraftAdvancement advancement) {
        return PaperAdventure.toAdventure(Advancement.name(advancement.getHandle()));
    }

    public static org.bukkit.advancement.Advancement getParent(CraftAdvancement advancement) {
        return advancement.getHandle().value().parent()
            .map(id -> manager().get(id))
            .map(PaperAdvancements::bukkit)
            .orElse(null);
    }

    public static Collection<org.bukkit.advancement.Advancement> getChildren(CraftAdvancement advancement) {
        AdvancementNode node = manager().tree().get(advancement.getHandle());
        if (node == null) {
            return List.of();
        }
        List<org.bukkit.advancement.Advancement> children = new ArrayList<>();
        for (AdvancementNode child : node.children()) {
            children.add(bukkit(child.holder()));
        }
        return List.copyOf(children);
    }

    public static org.bukkit.advancement.Advancement getRoot(CraftAdvancement advancement) {
        AdvancementHolder handle = advancement.getHandle();
        AdvancementNode node = manager().tree().get(handle);
        return bukkit(Objects.requireNonNull(node, "could not find internal advancement node for advancement "
            + handle.id()).root().holder());
    }

    private static org.bukkit.advancement.Advancement bukkit(AdvancementHolder holder) {
        return ((AdvancementHolderBridge) (Object) holder).bridge$getBukkit();
    }

    private static ServerAdvancementManager manager() {
        MinecraftServer server = ((CraftServer) Bukkit.getServer()).getServer();
        return server.getAdvancements();
    }
}
