/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.config;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.izzel.arclight.common.prts.PrtsSwitches;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.v.CraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The {@code /prts} command: {@code reload} re-reads the configuration, {@code status} prints the
 * directory, the switches in effect, the problems of the last read and the status lines of every
 * registered extension. Both command worlds are served, because each reaches only one of them.
 */
public final class PrtsCommand {

    private static final String NAME = "prts";

    private static final String PERMISSION = "prts.command";

    private static final int PERMISSION_LEVEL = 2;

    private static final Map<String, PrtsCommandExtension> EXTENSIONS = new ConcurrentHashMap<>();

    private PrtsCommand() {
    }

    /** Registers a subtree of another layer; a later registration under the same name replaces it. */
    public static void registerExtension(PrtsCommandExtension extension) {
        if (extension != null && extension.name() != null && !extension.name().isBlank()) {
            EXTENSIONS.put(extension.name(), extension);
        }
    }

    /** Adds the command to a brigadier dispatcher; every rebuild has to be fed again. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(node());
    }

    /**
     * Adds the command to the Bukkit command map; before the server exists this does nothing, and the
     * platform hook fires again on every later rebuild of the dispatcher.
     */
    public static void registerInCommandMap() {
        try {
            if (Bukkit.getServer() instanceof CraftServer server) {
                server.getCommandMap().register("arclight", new BukkitView());
            }
        } catch (Throwable ignored) {
                // An unavailable command map must not break server start; the dispatcher keeps working.
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> node() {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(NAME)
            .requires(source -> source.hasPermission(PERMISSION_LEVEL))
            .executes(context -> reply(context.getSource(), usageLines()))
            .then(Commands.literal("reload")
                .executes(context -> reply(context.getSource(), reload())))
            .then(Commands.literal("status")
                .executes(context -> reply(context.getSource(), status()))
                .then(Commands.literal("cores")
                    .executes(context -> reply(context.getSource(), statusCores())))
                .then(Commands.literal("workers")
                    .executes(context -> reply(context.getSource(), statusWorkers()))));
        for (PrtsCommandExtension extension : extensions()) {
            node.then(extensionNode(extension));
        }
        return node;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> extensionNode(
        PrtsCommandExtension extension) {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(extension.name())
            .executes(context -> reply(context.getSource(), extension.run(List.of())));
        for (String subcommand : extension.subcommands()) {
            node.then(Commands.literal(subcommand)
                .executes(context -> reply(context.getSource(), extension.run(List.of(subcommand))))
                .then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(context -> reply(context.getSource(), extension.run(List.of(subcommand,
                        StringArgumentType.getString(context, "args")))))));
        }
        return node;
    }

    private static int reply(CommandSourceStack source, List<String> lines) {
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static final String TAG = "§b[PRTS]§r ";

    private static List<String> reload() {
        PrtsConfigManager.reload();
        List<String> lines = new ArrayList<>();
        lines.add(TAG + "§aConfiguration reloaded.");
        for (PrtsCommandExtension extension : extensions()) {
            lines.addAll(extension.reloadLines());
        }
        lines.add(modSupportSummary());
        lines.addAll(upgrades());
        lines.addAll(problems());
        return lines;
    }

    private static List<String> status() {
        List<String> lines = new ArrayList<>();
        lines.add(TAG + "§b§l=== PRTS Server Status ===");
        for (PrtsCommandExtension extension : extensions()) {
            lines.addAll(extension.statusLines());
        }
        lines.add(modSupportSummary());
        lines.addAll(upgrades());
        lines.addAll(problems());
        lines.add(TAG + "§7Tip: §b/prts status workers §7(workers) §8| §b/prts status cores §7(all cores) §8| §b/prts kernel modcompat");
        return lines;
    }

    private static List<String> statusCores() {
        List<String> lines = new ArrayList<>();
        for (PrtsCommandExtension extension : extensions()) {
            lines.addAll(extension.coresLines());
        }
        if (lines.isEmpty()) {
            lines.add(TAG + "§ePer-core metrics unavailable.");
        }
        return lines;
    }

    private static List<String> statusWorkers() {
        List<String> lines = new ArrayList<>();
        for (PrtsCommandExtension extension : extensions()) {
            lines.addAll(extension.workersLines());
        }
        if (lines.isEmpty()) {
            lines.add(TAG + "§eWorker thread metrics unavailable.");
        }
        return lines;
    }

    private static String modSupportSummary() {
        if (!PrtsSwitches.enabled(PrtsConfigManager.MODSUPPORT)) {
            return TAG + "§7Mod Patches: §eDisabled";
        }
        Map<String, Boolean> features = PrtsConfigManager.features(PrtsConfigManager.MODSUPPORT);
        int enabled = 0;
        for (Boolean value : features.values()) {
            if (Boolean.TRUE.equals(value)) {
                enabled++;
            }
        }
        return TAG + "§7Mod Patches: §aActive §7(§f" + enabled + "§7/" + features.size() + " guards enabled)";
    }

    private static List<String> upgrades() {
        List<String> lines = new ArrayList<>();
        PrtsConfigManager.upgrades().forEach((category, upgrade) ->
            lines.add(TAG + "§eConfig upgraded: §7" + upgrade));
        return lines;
    }

    private static List<String> problems() {
        List<String> lines = new ArrayList<>();
        PrtsConfigManager.problems().forEach((category, problem) ->
            lines.add(TAG + "§cConfig problem: §f" + category + "§7: " + problem));
        return lines;
    }

    private static List<PrtsCommandExtension> extensions() {
        List<String> names = new ArrayList<>(EXTENSIONS.keySet());
        names.sort(String::compareTo);
        List<PrtsCommandExtension> ordered = new ArrayList<>(names.size());
        for (String name : names) {
            ordered.add(EXTENSIONS.get(name));
        }
        return ordered;
    }

    private static List<String> usageLines() {
        List<String> lines = new ArrayList<>();
        lines.add(TAG + "§b§lCommands:");
        lines.add("  §b/prts status [cores|workers] §7- Show engine, CPU, thread, worker, and core utilization");
        lines.add("  §b/prts reload §7- Reload prts-config/ without restarting");
        for (PrtsCommandExtension extension : extensions()) {
            StringBuilder line = new StringBuilder("  §b/prts ").append(extension.name());
            if (!extension.subcommands().isEmpty()) {
                line.append(" §7[").append(String.join("|", extension.subcommands())).append(']');
            }
            lines.add(line.toString());
        }
        return lines;
    }

    private static String usage() {
        StringBuilder builder = new StringBuilder("/prts status | /prts reload");
        for (PrtsCommandExtension extension : extensions()) {
            builder.append(" | /prts ").append(extension.name());
            if (!extension.subcommands().isEmpty()) {
                builder.append(" [").append(String.join("|", extension.subcommands())).append(']');
            }
        }
        return builder.toString();
    }

    /** Bukkit-side view of the same command: the command map label plus the permission a plugin can grant. */
    private static final class BukkitView extends Command {

        private BukkitView() {
            super(NAME);
            setDescription("PRTS server administration");
            setPermission(PERMISSION);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            if (!testPermission(sender)) {
                return true;
            }
            setUsage(usage());
            if (args.length == 1 && "reload".equalsIgnoreCase(args[0])) {
                send(sender, reload());
            } else if (args.length == 1 && "status".equalsIgnoreCase(args[0])) {
                send(sender, status());
            } else if (args.length == 2 && "status".equalsIgnoreCase(args[0])
                && "cores".equalsIgnoreCase(args[1])) {
                send(sender, statusCores());
            } else if (args.length == 2 && "status".equalsIgnoreCase(args[0])
                && "workers".equalsIgnoreCase(args[1])) {
                send(sender, statusWorkers());
            } else if (args.length >= 1 && EXTENSIONS.containsKey(args[0])) {
                send(sender, EXTENSIONS.get(args[0]).run(rest(args)));
            } else {
                send(sender, usageLines());
            }
            return true;
        }

        private static List<String> rest(String[] args) {
            List<String> rest = new ArrayList<>(args.length - 1);
            for (int index = 1; index < args.length; index++) {
                rest.add(args[index]);
            }
            return rest;
        }

        private static void send(CommandSender sender, List<String> lines) {
            for (String line : lines) {
                sender.sendMessage(line);
            }
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
            if (args.length == 1) {
                List<String> names = new ArrayList<>();
                names.add("reload");
                names.add("status");
                for (PrtsCommandExtension extension : extensions()) {
                    names.add(extension.name());
                }
                return names;
            }
            if (args.length == 2 && "status".equalsIgnoreCase(args[0])) {
                return List.of("cores", "workers");
            }
            if (args.length >= 2 && EXTENSIONS.containsKey(args[0])) {
                return EXTENSIONS.get(args[0]).complete(rest(args));
            }
            return List.of();
        }
    }
}
