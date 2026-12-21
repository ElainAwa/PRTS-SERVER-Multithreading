/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.advancement.AdvancementDisplay;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.v.advancement.CraftAdvancement;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.inventory.ItemStack;

public final class PaperAdvancementDisplays {

    private PaperAdvancementDisplays() {
    }

    public static AdvancementDisplay getDisplay(CraftAdvancement advancement) {
        return advancement.getHandle().value().display().map(PaperDisplay::new).orElse(null);
    }

    private record PaperDisplay(DisplayInfo handle) implements AdvancementDisplay {

        @Override
        public Frame frame() {
            return switch (this.handle.getType()) {
                case TASK -> Frame.TASK;
                case CHALLENGE -> Frame.CHALLENGE;
                case GOAL -> Frame.GOAL;
            };
        }

        @Override
        public net.kyori.adventure.text.Component title() {
            return PaperAdventure.toAdventure(this.handle.getTitle());
        }

        @Override
        public net.kyori.adventure.text.Component description() {
            return PaperAdventure.toAdventure(this.handle.getDescription());
        }

        @Override
        public ItemStack icon() {
            return CraftItemStack.asBukkitCopy(this.handle.getIcon());
        }

        @Override
        public boolean doesShowToast() {
            return this.handle.shouldShowToast();
        }

        @Override
        public boolean doesAnnounceToChat() {
            return this.handle.shouldAnnounceChat();
        }

        @Override
        public boolean isHidden() {
            return this.handle.isHidden();
        }

        @Override
        public NamespacedKey backgroundPath() {
            return this.handle.getBackground().map(CraftNamespacedKey::fromMinecraft).orElse(null);
        }

        @Override
        public net.kyori.adventure.text.Component displayName() {
            AdvancementType type = this.handle.getType();
            return this.title().color(switch (type) {
                case TASK, GOAL -> net.kyori.adventure.text.format.NamedTextColor.GREEN;
                case CHALLENGE -> net.kyori.adventure.text.format.NamedTextColor.DARK_PURPLE;
            });
        }
    }
}
