/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.chat;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * Renders one chat component for one viewer.
 */
public interface ChatRenderer {

    Component render(Player source, Component sourceDisplayName, Component message, Audience viewer);

    ChatRenderer DEFAULT = (source, sourceDisplayName, message, viewer) -> message;

    static ChatRenderer defaultRenderer() {
        return DEFAULT;
    }

    static ChatRenderer viewerUnaware(ViewerUnaware renderer) {
        return (source, sourceDisplayName, message, viewer) -> renderer.render(source, sourceDisplayName, message);
    }

    interface ViewerUnaware {

        Component render(Player source, Component sourceDisplayName, Component message);
    }

    interface Default extends ChatRenderer, ViewerUnaware {
    }
}
