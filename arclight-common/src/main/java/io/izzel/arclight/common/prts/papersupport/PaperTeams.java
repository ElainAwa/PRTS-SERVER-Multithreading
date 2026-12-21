/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.minecraft.ChatFormatting;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.scoreboard.Team;

import java.util.Collection;

public final class PaperTeams {

    private PaperTeams() {
    }

    public static void addEntities(Team team, Collection<Entity> entities) {
        Preconditions.checkArgument(entities != null, "Entities cannot be null");
        for (Entity entity : entities) {
            addEntity(team, entity);
        }
    }

    public static void addEntity(Team team, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        team.addEntry(scoreboardName(entity));
    }

    public static void addEntries(Team team, Collection<String> entries) {
        Preconditions.checkArgument(entries != null, "Entries cannot be null");
        for (String entry : entries) {
            team.addEntry(entry);
        }
    }

    public static TextColor color(Scoreboard scoreboard, PlayerTeam team) {
        checkState(scoreboard, team);
        Integer rgb = team.getColor().getColor();
        if (rgb == null) {
            throw new IllegalStateException("Team colors must have hex values");
        }
        TextColor color = TextColor.color(rgb);
        if (!(color instanceof NamedTextColor named)) {
            throw new IllegalStateException("Team doesn't have a NamedTextColor");
        }
        return named;
    }

    public static void color(Scoreboard scoreboard, PlayerTeam team, NamedTextColor color) {
        checkState(scoreboard, team);
        if (color == null) {
            team.setColor(ChatFormatting.RESET);
            return;
        }
        ChatFormatting formatting = ChatFormatting.getByName(color.toString());
        team.setColor(formatting == null ? ChatFormatting.RESET : formatting);
    }

    public static Component displayName(Scoreboard scoreboard, PlayerTeam team) {
        checkState(scoreboard, team);
        return PaperAdventure.toAdventure(team.getDisplayName());
    }

    public static void displayName(Scoreboard scoreboard, PlayerTeam team, Component displayName) {
        checkState(scoreboard, team);
        team.setDisplayName(PaperAdventure.toVanilla(displayName == null ? Component.empty() : displayName));
    }

    public static boolean hasColor(Scoreboard scoreboard, PlayerTeam team) {
        checkState(scoreboard, team);
        return team.getColor().getColor() != null;
    }

    public static boolean hasEntity(Team team, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        return team.hasEntry(scoreboardName(entity));
    }

    public static Component prefix(Scoreboard scoreboard, PlayerTeam team) {
        checkState(scoreboard, team);
        return PaperAdventure.toAdventure(team.getPlayerPrefix());
    }

    public static void prefix(Scoreboard scoreboard, PlayerTeam team, Component prefix) {
        checkState(scoreboard, team);
        team.setPlayerPrefix(PaperAdventure.toVanilla(prefix == null ? Component.empty() : prefix));
    }

    public static boolean removeEntities(Team team, Collection<Entity> entities) {
        Preconditions.checkArgument(entities != null, "Entities cannot be null");
        boolean removed = false;
        for (Entity entity : entities) {
            removed |= removeEntity(team, entity);
        }
        return removed;
    }

    public static boolean removeEntity(Team team, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        return team.removeEntry(scoreboardName(entity));
    }

    public static boolean removeEntries(Team team, Collection<String> entries) {
        Preconditions.checkArgument(entries != null, "Entries cannot be null");
        boolean removed = false;
        for (String entry : entries) {
            removed |= team.removeEntry(entry);
        }
        return removed;
    }

    public static Component suffix(Scoreboard scoreboard, PlayerTeam team) {
        checkState(scoreboard, team);
        return PaperAdventure.toAdventure(team.getPlayerSuffix());
    }

    public static void suffix(Scoreboard scoreboard, PlayerTeam team, Component suffix) {
        checkState(scoreboard, team);
        team.setPlayerSuffix(PaperAdventure.toVanilla(suffix == null ? Component.empty() : suffix));
    }

    private static void checkState(Scoreboard scoreboard, PlayerTeam team) {
        Preconditions.checkState(scoreboard.getPlayerTeam(team.getName()) != null, "Unregistered scoreboard component");
    }

    private static String scoreboardName(Entity entity) {
        return ((CraftEntity) entity).getHandle().getScoreboardName();
    }
}
