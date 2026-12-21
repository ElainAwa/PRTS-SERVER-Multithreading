/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.mod.server.ArclightServer;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.bukkit.craftbukkit.v.util.CraftChatMessage;

/**
 * Converts Adventure components and vanilla components through vanilla JSON.
 */
public final class PaperAdventure {

    private static final GsonComponentSerializer GSON = GsonComponentSerializer.gson();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private PaperAdventure() {
    }

    public static Component toVanilla(net.kyori.adventure.text.Component adventure) {
        return toVanilla(adventure, registries());
    }

    public static Component toVanilla(net.kyori.adventure.text.Component adventure, HolderLookup.Provider registries) {
        if (adventure == null) {
            return null;
        }
        return Component.Serializer.fromJson(GSON.serialize(adventure), registries);
    }

    public static net.kyori.adventure.text.Component toAdventure(Component vanilla) {
        return toAdventure(vanilla, registries());
    }

    public static net.kyori.adventure.text.Component toAdventure(Component vanilla, HolderLookup.Provider registries) {
        if (vanilla == null) {
            return null;
        }
        return GSON.deserialize(Component.Serializer.toJson(vanilla, registries));
    }

    // Bukkit string fields and ping/open packets still parse legacy text, so stored values stay legacy.
    public static net.kyori.adventure.text.Component readText(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return toAdventure(CraftChatMessage.fromJSONOrString(text));
        } catch (Throwable ignored) {
            // CraftChatMessage needs a live server registry accessor that unit tests do not provide.
            return LEGACY.deserialize(text);
        }
    }

    public static String writeText(net.kyori.adventure.text.Component message) {
        if (message == null) {
            return "";
        }
        try {
            Component vanilla = toVanilla(message);
            return vanilla == null ? "" : CraftChatMessage.fromComponent(vanilla);
        } catch (Throwable ignored) {
            return LEGACY.serialize(message);
        }
    }

    private static HolderLookup.Provider registries() {
        try {
            MinecraftServer server = ArclightServer.getMinecraftServer();
            if (server != null) {
                return server.registryAccess();
            }
        } catch (Throwable ignored) {
            // Tests and early conversion run before the server singleton exists.
        }
        return RegistryAccess.EMPTY;
    }
}
