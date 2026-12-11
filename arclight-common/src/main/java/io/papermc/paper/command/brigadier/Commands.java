/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Commands extends io.papermc.paper.plugin.lifecycle.event.registrar.Registrar {

    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<io.papermc.paper.command.brigadier.CommandSourceStack> literal(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> com.mojang.brigadier.builder.RequiredArgumentBuilder<io.papermc.paper.command.brigadier.CommandSourceStack, T> argument(java.lang.String arg0, com.mojang.brigadier.arguments.ArgumentType<T> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.CommandDispatcher<io.papermc.paper.command.brigadier.CommandSourceStack> getDispatcher();

    public default java.util.Set<java.lang.String> register(com.mojang.brigadier.tree.LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<java.lang.String> register(com.mojang.brigadier.tree.LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<java.lang.String> register(com.mojang.brigadier.tree.LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> arg0, java.util.Collection<java.lang.String> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<java.lang.String> register(com.mojang.brigadier.tree.LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> arg0, java.lang.String arg1, java.util.Collection<java.lang.String> arg2);

    public java.util.Set<java.lang.String> register(io.papermc.paper.plugin.configuration.PluginMeta arg0, com.mojang.brigadier.tree.LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> arg1, java.lang.String arg2, java.util.Collection<java.lang.String> arg3);

    public java.util.Set<java.lang.String> registerWithFlags(io.papermc.paper.plugin.configuration.PluginMeta arg0, com.mojang.brigadier.tree.LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> arg1, java.lang.String arg2, java.util.Collection<java.lang.String> arg3, java.util.Set<io.papermc.paper.command.brigadier.CommandRegistrationFlag> arg4);

    public default java.util.Set<java.lang.String> register(java.lang.String arg0, io.papermc.paper.command.brigadier.BasicCommand arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<java.lang.String> register(java.lang.String arg0, java.lang.String arg1, io.papermc.paper.command.brigadier.BasicCommand arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<java.lang.String> register(java.lang.String arg0, java.util.Collection<java.lang.String> arg1, io.papermc.paper.command.brigadier.BasicCommand arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<java.lang.String> register(java.lang.String arg0, java.lang.String arg1, java.util.Collection<java.lang.String> arg2, io.papermc.paper.command.brigadier.BasicCommand arg3);

    public java.util.Set<java.lang.String> register(io.papermc.paper.plugin.configuration.PluginMeta arg0, java.lang.String arg1, java.lang.String arg2, java.util.Collection<java.lang.String> arg3, io.papermc.paper.command.brigadier.BasicCommand arg4);
}
