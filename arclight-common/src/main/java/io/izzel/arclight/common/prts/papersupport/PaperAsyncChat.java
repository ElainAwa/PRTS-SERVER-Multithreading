/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.audience.MessageType;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.util.CraftChatMessage;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.plugin.PluginManager;

import java.util.AbstractSet;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

public final class PaperAsyncChat {

    private static final Map<AsyncPlayerChatEvent, CustomChat> CUSTOM =
        Collections.synchronizedMap(new WeakHashMap<>());

    private PaperAsyncChat() {
    }

    public static void fire(PluginManager plugins, AsyncPlayerChatEvent legacy, boolean async) {
        if (legacy.isCancelled()) {
            return;
        }
        Component original = component(legacy.getMessage());
        AsyncChatEvent paper = new AsyncChatEvent(async, legacy.getPlayer(), viewers(legacy.getRecipients()),
            ChatRenderer.defaultRenderer(), original, original, null);
        plugins.callEvent(paper);
        apply(legacy, original, paper);
    }

    public static void apply(AsyncPlayerChatEvent legacy, Component original, AsyncChatEvent paper) {
        CUSTOM.remove(legacy);
        if (paper.isCancelled()) {
            legacy.setCancelled(true);
            return;
        }
        ChatRenderer renderer = paper.renderer() == null ? ChatRenderer.defaultRenderer() : paper.renderer();
        Component message = paper.message() == null ? Component.empty() : paper.message();
        if (renderer instanceof ChatRenderer.Default) {
            if (!message.equals(original)) {
                // The legacy broadcast still wraps this body in the existing format.
                legacy.setMessage(PaperAdventure.writeText(message));
            }
            return;
        }
        CUSTOM.put(legacy, new CustomChat(renderer, displayName(legacy.getPlayer()), message));
    }

    /**
     * Sends a custom renderer result as vanilla components.
     *
     * @return true when the string broadcast must be skipped
     */
    public static boolean deliverCustom(AsyncPlayerChatEvent legacy, Set<Player> recipients) {
        CustomChat custom = CUSTOM.remove(legacy);
        if (custom == null) {
            return false;
        }
        if (legacy.isCancelled()) {
            return true;
        }
        Player speaker = legacy.getPlayer();
        Component consoleLine = null;
        for (Player viewer : recipients) {
            Component rendered = custom.renderer.render(speaker, custom.displayName, custom.message, viewer);
            send(viewer, rendered);
            if (consoleLine == null) {
                consoleLine = rendered;
            }
        }
        if (consoleLine == null) {
            consoleLine = custom.renderer.render(speaker, custom.displayName, custom.message,
                Bukkit.getConsoleSender());
        }
        Bukkit.getConsoleSender().sendMessage(PaperAdventure.writeText(consoleLine));
        return true;
    }

    public static void sendFormatted(Player recipient, String formatted) {
        if (recipient instanceof CraftPlayer craft) {
            craft.getHandle().sendSystemMessage(CraftChatMessage.fromJSONOrString(formatted));
            return;
        }
        recipient.sendMessage(formatted);
    }

    private static Component component(String message) {
        Component read = PaperAdventure.readText(message);
        return read == null ? Component.empty() : read;
    }

    private static Component displayName(Player player) {
        if (player == null) {
            return Component.empty();
        }
        if (player instanceof CraftPlayer) {
            Component adventure = player.displayName();
            return adventure == null ? Component.empty() : adventure;
        }
        Component named = PaperAdventure.readText(player.getDisplayName());
        return named == null ? Component.empty() : named;
    }

    private static void send(Player player, Component message) {
        if (player instanceof CraftPlayer craft) {
            craft.getHandle().sendSystemMessage(PaperAdventure.toVanilla(message));
            return;
        }
        player.sendMessage(PaperAdventure.writeText(message));
    }

    private static Set<Audience> viewers(Set<Player> players) {
        return new AbstractSet<>() {
            @Override
            public Iterator<Audience> iterator() {
                Iterator<Player> source = players.iterator();
                return new Iterator<>() {
                    @Override
                    public boolean hasNext() {
                        return source.hasNext();
                    }

                    @Override
                    public Audience next() {
                        return new PlayerAudience(source.next());
                    }

                    @Override
                    public void remove() {
                        source.remove();
                    }
                };
            }

            @Override
            public int size() {
                return players.size();
            }

            @Override
            public boolean contains(Object candidate) {
                return players.contains(playerOf(candidate));
            }

            @Override
            public boolean remove(Object candidate) {
                return players.remove(playerOf(candidate));
            }
        };
    }

    private static Object playerOf(Object candidate) {
        if (candidate instanceof PlayerAudience audience) {
            return audience.player;
        }
        return candidate;
    }

    private static final class CustomChat {

        private final ChatRenderer renderer;
        private final Component displayName;
        private final Component message;

        private CustomChat(ChatRenderer renderer, Component displayName, Component message) {
            this.renderer = renderer;
            this.displayName = displayName;
            this.message = message;
        }
    }

    private static final class PlayerAudience implements Audience {

        private final Player player;

        private PlayerAudience(Player player) {
            this.player = player;
        }

        @Override
        public void sendMessage(Identity source, Component message, MessageType type) {
            if (this.player == null) {
                return;
            }
            send(this.player, message);
        }
    }
}
