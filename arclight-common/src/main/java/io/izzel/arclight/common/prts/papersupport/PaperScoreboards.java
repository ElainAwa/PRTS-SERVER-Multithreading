/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.network.chat.numbers.FixedFormatBridge;
import io.izzel.arclight.common.bridge.core.network.chat.numbers.StyledFormatBridge;
import io.papermc.paper.scoreboard.numbers.FixedFormat;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import io.papermc.paper.scoreboard.numbers.StyledFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.Style;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import org.bukkit.craftbukkit.v.scoreboard.CraftScoreboard;
import org.bukkit.entity.Entity;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Team;

import java.util.Set;

public final class PaperScoreboards {

    private PaperScoreboards() {
    }

    public static Team getEntityTeam(CraftScoreboard scoreboard, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        return scoreboard.getEntryTeam(entity.getScoreboardEntryName());
    }

    public static Set<Score> getScoresFor(CraftScoreboard scoreboard, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        return scoreboard.getScores(entity.getScoreboardEntryName());
    }

    public static void resetScoresFor(CraftScoreboard scoreboard, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        scoreboard.resetScores(entity.getScoreboardEntryName());
    }

    public static org.bukkit.scoreboard.Objective registerNewObjective(
            CraftScoreboard scoreboard,
            String name,
            String criteria,
            Component displayName
    ) {
        return registerNewObjective(scoreboard, name, criteria, displayName, RenderType.INTEGER);
    }

    public static org.bukkit.scoreboard.Objective registerNewObjective(
            CraftScoreboard scoreboard,
            String name,
            String criteria,
            Component displayName,
            RenderType renderType
    ) {
        return scoreboard.registerNewObjective(name, criteria, legacy(displayName), renderType);
    }

    public static org.bukkit.scoreboard.Objective registerNewObjective(
            CraftScoreboard scoreboard,
            String name,
            Criteria criteria,
            Component displayName
    ) {
        return registerNewObjective(scoreboard, name, criteria, displayName, RenderType.INTEGER);
    }

    public static org.bukkit.scoreboard.Objective registerNewObjective(
            CraftScoreboard scoreboard,
            String name,
            Criteria criteria,
            Component displayName,
            RenderType renderType
    ) {
        return scoreboard.registerNewObjective(name, criteria, legacy(displayName), renderType);
    }

    public static Component displayName(Objective objective) {
        return PaperAdventure.toAdventure(objective.getDisplayName());
    }

    public static void displayName(Objective objective, Component displayName) {
        objective.setDisplayName(PaperAdventure.toVanilla(displayName == null ? Component.empty() : displayName));
    }

    public static Score getScoreFor(org.bukkit.scoreboard.Objective objective, Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        return objective.getScore(entity.getScoreboardEntryName());
    }

    public static NumberFormat numberFormat(Objective objective) {
        return toPaper(objective.numberFormat());
    }

    public static void numberFormat(Objective objective, NumberFormat format) {
        objective.setNumberFormat(toVanilla(format));
    }

    public static boolean willAutoUpdateDisplay(Objective objective) {
        return objective.displayAutoUpdate();
    }

    public static void setAutoUpdateDisplay(Objective objective, boolean autoUpdateDisplay) {
        objective.setDisplayAutoUpdate(autoUpdateDisplay);
    }

    public static Component customName(Score score, Scoreboard board, Objective objective) {
        ScoreHolder entry = holder(score);
        ReadOnlyScoreInfo info = board.getPlayerScoreInfo(entry, objective);
        if (info == null) {
            return null;
        }
        net.minecraft.network.chat.Component display = board.getOrCreatePlayerScore(entry, objective).display();
        return display == null ? null : PaperAdventure.toAdventure(display);
    }

    public static void customName(Score score, Scoreboard board, Objective objective, Component customName) {
        board.getOrCreatePlayerScore(holder(score), objective)
            .display(customName == null ? null : PaperAdventure.toVanilla(customName));
    }

    public static boolean isTriggerable(Score score, Scoreboard board, Objective objective) {
        if (score.getObjective().getTrackedCriteria() != Criteria.TRIGGER) {
            return false;
        }
        ReadOnlyScoreInfo info = board.getPlayerScoreInfo(holder(score), objective);
        return info != null && !info.isLocked();
    }

    public static void setTriggerable(Score score, Scoreboard board, Objective objective, boolean triggerable) {
        Preconditions.checkArgument(
            score.getObjective().getTrackedCriteria() == Criteria.TRIGGER,
            "the criteria isn't 'trigger'"
        );
        ScoreAccess access = board.getOrCreatePlayerScore(holder(score), objective);
        if (triggerable) {
            access.unlock();
        } else {
            access.lock();
        }
    }

    public static NumberFormat numberFormat(Score score, Scoreboard board, Objective objective) {
        ReadOnlyScoreInfo info = board.getPlayerScoreInfo(holder(score), objective);
        return info == null ? null : toPaper(info.numberFormat());
    }

    public static void numberFormat(Score score, Scoreboard board, Objective objective, NumberFormat format) {
        board.getOrCreatePlayerScore(holder(score), objective).numberFormatOverride(toVanilla(format));
    }

    public static void resetScore(Score score, Scoreboard board, Objective objective) {
        board.resetSinglePlayerScore(holder(score), objective);
    }

    private static ScoreHolder holder(Score score) {
        return () -> score.getEntry();
    }

    private static String legacy(Component displayName) {
        return displayName == null ? "" : PaperAdventure.writeText(displayName);
    }

    private static NumberFormat toPaper(net.minecraft.network.chat.numbers.NumberFormat format) {
        if (format == null) {
            return null;
        }
        if (format instanceof BlankFormat) {
            return NumberFormat.blank();
        }
        if (format instanceof net.minecraft.network.chat.numbers.FixedFormat fixed) {
            Component value = PaperAdventure.toAdventure(((FixedFormatBridge) (Object) fixed).bridge$getValue());
            return NumberFormat.fixed(value);
        }
        if (format instanceof net.minecraft.network.chat.numbers.StyledFormat styled) {
            net.minecraft.network.chat.Style style = ((StyledFormatBridge) (Object) styled).bridge$getStyle();
            return NumberFormat.styled(PaperAdventure.toAdventure(
                net.minecraft.network.chat.Component.empty().withStyle(style)
            ).style());
        }
        throw new IllegalArgumentException("Unknown format type " + format.getClass());
    }

    private static net.minecraft.network.chat.numbers.NumberFormat toVanilla(NumberFormat format) {
        if (format == null) {
            return null;
        }
        if (format instanceof FixedFormat fixed) {
            return new net.minecraft.network.chat.numbers.FixedFormat(PaperAdventure.toVanilla(fixed.component()));
        }
        if (format instanceof StyledFormat styled) {
            Style style = styled.style();
            return new net.minecraft.network.chat.numbers.StyledFormat(
                PaperAdventure.toVanilla(Component.text("0", style)).getStyle()
            );
        }
        if (format.equals(NumberFormat.blank())) {
            return BlankFormat.INSTANCE;
        }
        throw new IllegalArgumentException("Unknown format type " + format.getClass());
    }
}
