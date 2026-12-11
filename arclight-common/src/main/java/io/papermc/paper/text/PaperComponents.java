/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.text;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class PaperComponents {

    private PaperComponents() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.Component resolveWithContext(net.kyori.adventure.text.Component arg0, org.bukkit.command.CommandSender arg1, org.bukkit.entity.Entity arg2) throws java.io.IOException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.Component resolveWithContext(net.kyori.adventure.text.Component arg0, org.bukkit.command.CommandSender arg1, org.bukkit.entity.Entity arg2, boolean arg3) throws java.io.IOException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.flattener.ComponentFlattener flattener() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.serializer.plain.PlainComponentSerializer plainSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer plainTextSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.serializer.gson.GsonComponentSerializer gsonSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.serializer.gson.GsonComponentSerializer colorDownsamplingGsonSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer legacySectionSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
