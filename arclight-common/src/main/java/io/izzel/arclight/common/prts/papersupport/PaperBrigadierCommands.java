/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandRegistrationFlag;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventOwner;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class PaperBrigadierCommands implements Commands {

    static final PaperBrigadierCommands INSTANCE = new PaperBrigadierCommands();

    private CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    private final Set<String> registeredLabels = new HashSet<>();
    private final Map<String, Set<String>> labelsByPlugin = new HashMap<>();
    private LifecycleEventOwner currentOwner;
    private boolean valid;

    private PaperBrigadierCommands() {
    }

    CommandDispatcher<CommandSourceStack> dispatcher() {
        return this.dispatcher;
    }

    void setCurrentOwner(LifecycleEventOwner owner) {
        this.currentOwner = owner;
    }

    void prepareFire() {
        this.valid = true;
        this.clearRegistered();
    }

    void invalidate() {
        this.valid = false;
        this.currentOwner = null;
        this.exposeRegisteredCommands();
    }

    @Override
    public CommandDispatcher<CommandSourceStack> getDispatcher() {
        if (!this.valid) {
            throw new IllegalStateException("Cannot access the dispatcher in this context");
        }
        return this.dispatcher;
    }

    @Override
    public Set<String> register(
            LiteralCommandNode<CommandSourceStack> node,
            String description,
            Collection<String> aliases
    ) {
        return this.register(requireOwner().getPluginMeta(), node, description, aliases);
    }

    @Override
    public Set<String> register(
            PluginMeta pluginMeta,
            LiteralCommandNode<CommandSourceStack> node,
            String description,
            Collection<String> aliases
    ) {
        return this.registerWithFlags(pluginMeta, node, description, aliases, Set.of());
    }

    @Override
    public Set<String> registerWithFlags(
            PluginMeta pluginMeta,
            LiteralCommandNode<CommandSourceStack> node,
            String description,
            Collection<String> aliases,
            Set<CommandRegistrationFlag> flags
    ) {
        requireValid();
        String namespace = pluginMeta.getName().toLowerCase(Locale.ROOT);
        String literal = node.getLiteral();
        Set<String> registered = new HashSet<>();
        if (this.addNode(copyLiteral(namespace + ":" + literal, node), true)) {
            registered.add(namespace + ":" + literal);
        }
        if (this.addNode(node, true)) {
            registered.add(literal);
        }
        List<String> registeredAliases = new ArrayList<>();
        for (String alias : aliases) {
            if (this.addNode(copyLiteral(alias, node), false)) {
                registeredAliases.add(alias);
            }
            String namespacedAlias = namespace + ":" + alias;
            if (this.addNode(copyLiteral(namespacedAlias, node), false)) {
                registeredAliases.add(namespacedAlias);
            }
        }
        registered.addAll(registeredAliases);
        this.registeredLabels.addAll(registered);
        this.labelsByPlugin.computeIfAbsent(pluginMeta.getName(), ignored -> new HashSet<>()).addAll(registered);
        for (String registeredLabel : registered) {
            this.registerBukkit(pluginMeta.getName(), registeredLabel, literal, description, List.of());
        }
        return registered.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(registered);
    }

    @Override
    public Set<String> register(String label, String description, Collection<String> aliases, BasicCommand command) {
        return this.register(requireOwner().getPluginMeta(), label, description, aliases, command);
    }

    @Override
    public Set<String> register(
            PluginMeta pluginMeta,
            String label,
            String description,
            Collection<String> aliases,
            BasicCommand command
    ) {
        LiteralArgumentBuilder<CommandSourceStack> builder = Commands.literal(label)
                .requires(stack -> command.canUse(stack.getSender()))
                .then(Commands.argument("args", StringArgumentType.greedyString())
                        .suggests((context, suggestions) -> suggest(command, context.getSource(), suggestions))
                        .executes(context -> {
                            command.execute(
                                    context.getSource(),
                                    splitArgs(context.getArgument("args", String.class))
                            );
                            return com.mojang.brigadier.Command.SINGLE_SUCCESS;
                        }))
                .executes(context -> {
                    command.execute(context.getSource(), new String[0]);
                    return com.mojang.brigadier.Command.SINGLE_SUCCESS;
                });
        if (command.permission() != null) {
            builder.requires(stack -> stack.getSender().hasPermission(command.permission())
                    && command.canUse(stack.getSender()));
        }
        return this.register(pluginMeta, builder.build(), description, aliases);
    }

    private void clearRegistered() {
        CommandMap commandMap = Bukkit.getCommandMap();
        for (String label : this.registeredLabels) {
            Command existing = commandMap.getCommand(label);
            if (existing instanceof PaperBrigadierBukkitCommand) {
                existing.unregister(commandMap);
                commandMap.getKnownCommands().remove(label);
            }
        }
        this.registeredLabels.clear();
        this.labelsByPlugin.clear();
        this.dispatcher = new CommandDispatcher<>();
    }

    void unregister(Plugin plugin) {
        Set<String> labels = this.labelsByPlugin.remove(plugin.getPluginMeta().getName());
        if (labels == null) {
            return;
        }
        CommandMap commandMap = Bukkit.getCommandMap();
        for (String label : labels) {
            Command existing = commandMap.getCommand(label);
            if (existing instanceof PaperBrigadierBukkitCommand) {
                existing.unregister(commandMap);
                commandMap.getKnownCommands().remove(label);
            }
            CommandNode<CommandSourceStack> node = this.dispatcher.getRoot().getChild(label);
            if (node != null) {
                this.dispatcher.getRoot().getChildren().remove(node);
            }
            this.registeredLabels.remove(label);
        }
    }

    private void exposeRegisteredCommands() {
        for (CommandNode<CommandSourceStack> child : this.dispatcher.getRoot().getChildren()) {
            if (this.registeredLabels.add(child.getName())) {
                this.registerBukkit("paper", child.getName(), child.getName(), null, List.of());
            }
        }
    }

    private void registerBukkit(
            String fallbackPrefix,
            String label,
            String executeLiteral,
            String description,
            List<String> aliases
    ) {
        CommandMap commandMap = Bukkit.getCommandMap();
        Command existing = commandMap.getCommand(label);
        if (existing instanceof PaperBrigadierBukkitCommand) {
            return;
        }
        if (existing != null) {
            return;
        }
        commandMap.register(
                fallbackPrefix,
                new PaperBrigadierBukkitCommand(label, executeLiteral, description, aliases)
        );
    }

    private boolean addNode(LiteralCommandNode<CommandSourceStack> node, boolean override) {
        CommandNode<CommandSourceStack> existing = this.dispatcher.getRoot().getChild(node.getLiteral());
        if (existing != null && !override) {
            return false;
        }
        if (existing != null) {
            this.dispatcher.getRoot().getChildren().remove(existing);
        }
        if (Bukkit.getCommandMap().getCommand(node.getLiteral()) != null
                && !(Bukkit.getCommandMap().getCommand(node.getLiteral()) instanceof PaperBrigadierBukkitCommand)
                && !node.getLiteral().contains(":")) {
            return false;
        }
        this.dispatcher.getRoot().addChild(node);
        return true;
    }

    private static LiteralCommandNode<CommandSourceStack> copyLiteral(
            String alias,
            LiteralCommandNode<CommandSourceStack> node
    ) {
        return Commands.literal(alias)
                .requires(node.getRequirement())
                .redirect(node)
                .build();
    }

    private LifecycleEventOwner requireOwner() {
        if (this.currentOwner == null) {
            throw new IllegalStateException("No lifecycle owner context is set");
        }
        return this.currentOwner;
    }

    private void requireValid() {
        if (!this.valid) {
            throw new IllegalStateException("Cannot register commands in this context");
        }
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(
            BasicCommand command,
            CommandSourceStack source,
            SuggestionsBuilder builder
    ) {
        String remaining = builder.getRemaining();
        String[] args = remaining.isEmpty() ? new String[] {""} : remaining.split(" ", -1);
        SuggestionsBuilder offset = builder.createOffset(builder.getInput().lastIndexOf(' ') + 1);
        for (String suggestion : command.suggest(source, args)) {
            offset.suggest(suggestion);
        }
        return offset.buildFuture();
    }

    private static String[] splitArgs(String raw) {
        if (raw == null || raw.isBlank()) {
            return new String[0];
        }
        return raw.split(" ");
    }
}
