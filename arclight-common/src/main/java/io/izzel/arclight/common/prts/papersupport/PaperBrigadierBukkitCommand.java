/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

final class PaperBrigadierBukkitCommand extends Command {

    private final String executeLiteral;

    PaperBrigadierBukkitCommand(String name, String executeLiteral, String description, List<String> aliases) {
        super(name, description == null ? "" : description, "/" + name, aliases);
        this.executeLiteral = executeLiteral;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        try {
            PaperBrigadierCommands.INSTANCE.dispatcher()
                    .execute(input(this.executeLiteral, args), new PaperBrigadierCommandSource(sender));
            return true;
        } catch (CommandSyntaxException ex) {
            sender.sendMessage(ex.getMessage());
            return false;
        }
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        PaperBrigadierCommandSource source = new PaperBrigadierCommandSource(sender);
        var parsed = PaperBrigadierCommands.INSTANCE.dispatcher().parse(input(this.executeLiteral, args), source);
        List<String> suggestions = new ArrayList<>();
        try {
            for (Suggestion suggestion : PaperBrigadierCommands.INSTANCE.dispatcher()
                    .getCompletionSuggestions(parsed)
                    .get()
                    .getList()) {
                suggestions.add(suggestion.getText());
            }
        } catch (Exception ignored) {
            return List.of();
        }
        return suggestions;
    }

    private static String input(String literal, String[] args) {
        StringBuilder input = new StringBuilder(literal);
        for (String arg : args) {
            input.append(' ').append(arg);
        }
        return input.toString();
    }
}
