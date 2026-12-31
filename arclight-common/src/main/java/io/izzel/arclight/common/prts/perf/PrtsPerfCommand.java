/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.perf;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.izzel.arclight.common.prts.config.PrtsCommand;
import io.izzel.arclight.common.prts.support.PrtsPerfSampler;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Brigadier command handler for {@code /prts perf}, open to all players with global single-session
 * and cooldown protection, supporting interactive chat views and packet-only 3D glow overlays.
 */
public final class PrtsPerfCommand implements PrtsCommand.PerfNodeProvider {

    private static final String TAG = "§b[PRTS Perf] §r";
    private static final long AUTO_RESCAN_STALE_SECONDS = 300L;
    private static final int OP_LEVEL = 2;

    private static final PrtsPerfCommand INSTANCE = new PrtsPerfCommand();

    private PrtsPerfCommand() {
    }

    public static PrtsCommand.PerfNodeProvider provider() {
        return INSTANCE;
    }

    @Override
    public LiteralArgumentBuilder<CommandSourceStack> buildNode() {
        return Commands.literal("perf")
            .executes(ctx -> handleDefault(ctx.getSource()))
            .then(Commands.literal("help")
                .executes(ctx -> sendUsage(ctx.getSource())))
            .then(Commands.literal("start")
                .executes(ctx -> handleStart(ctx.getSource(), PrtsPerfSampler.DEFAULT_DURATION_SECONDS))
                .then(Commands.argument("seconds", IntegerArgumentType.integer(
                        PrtsPerfSampler.MIN_DURATION_SECONDS, PrtsPerfSampler.MAX_DURATION_SECONDS))
                    .executes(ctx -> handleStart(ctx.getSource(),
                        IntegerArgumentType.getInteger(ctx, "seconds")))))
            .then(Commands.literal("stop")
                .requires(source -> source.hasPermission(OP_LEVEL))
                .executes(ctx -> handleStop(ctx.getSource())))
            .then(viewNode("summary"))
            .then(viewNode("chunks"))
            .then(viewNode("blocks"))
            .then(viewNode("entities"))
            .then(viewNode("types"))
            .then(nearNode())
            .then(glowNode());
    }

    @Override
    public void executeArgs(CommandSourceStack source, List<String> args) {
        if (args == null || args.isEmpty()) {
            handleDefault(source);
            return;
        }
        String sub = args.get(0).toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> sendUsage(source);
            case "start" -> handleStart(source, args.size() >= 2
                ? parseInt(args.get(1), PrtsPerfSampler.DEFAULT_DURATION_SECONDS)
                : PrtsPerfSampler.DEFAULT_DURATION_SECONDS);
            case "stop" -> {
                if (source.hasPermission(OP_LEVEL)) {
                    handleStop(source);
                } else {
                    source.sendSuccess(() -> Component.literal(TAG + "§c仅管理员可强制中止采样。"), false);
                }
            }
            case "summary", "chunks", "blocks", "entities", "types" -> {
                boolean worker = false;
                int page = 1;
                for (int i = 1; i < args.size(); i++) {
                    String a = args.get(i);
                    if ("worker".equalsIgnoreCase(a)) {
                        worker = true;
                    } else if (!"main".equalsIgnoreCase(a)) {
                        page = parseInt(a, page);
                    }
                }
                handleView(source, sub, worker, page);
            }
            case "near" -> {
                boolean worker = false;
                int radius = PrtsPerfGlowOverlay.DEFAULT_RADIUS;
                for (int i = 1; i < args.size(); i++) {
                    String a = args.get(i);
                    if ("worker".equalsIgnoreCase(a)) {
                        worker = true;
                    } else if (!"main".equalsIgnoreCase(a)) {
                        radius = parseInt(a, radius);
                    }
                }
                handleNear(source, radius, worker);
            }
            case "glow" -> {
                if (args.size() >= 2 && ("off".equalsIgnoreCase(args.get(1))
                        || "clear".equalsIgnoreCase(args.get(1)))) {
                    handleGlowOff(source);
                    return;
                }
                boolean worker = false;
                int radius = PrtsPerfGlowOverlay.DEFAULT_RADIUS;
                for (int i = 1; i < args.size(); i++) {
                    String a = args.get(i);
                    if ("worker".equalsIgnoreCase(a)) {
                        worker = true;
                    } else if (!"main".equalsIgnoreCase(a)) {
                        radius = parseInt(a, radius);
                    }
                }
                handleGlow(source, worker, radius);
            }
            default -> sendUsage(source);
        }
    }

    @Override
    public List<String> completeArgs(boolean isOp, List<String> args) {
        if (args.size() <= 1) {
            return isOp
                ? List.of("start", "stop", "summary", "chunks", "blocks", "entities", "types", "near", "glow", "help")
                : List.of("start", "summary", "chunks", "blocks", "entities", "types", "near", "glow", "help");
        }
        String sub = args.get(0).toLowerCase(Locale.ROOT);
        if (args.size() == 2) {
            return switch (sub) {
                case "start" -> List.of("5", "10", "15", "30");
                case "glow" -> List.of("main", "worker", "off");
                case "summary", "chunks", "blocks", "entities", "types", "near" -> List.of("main", "worker");
                default -> List.of();
            };
        }
        return List.of();
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private LiteralArgumentBuilder<CommandSourceStack> viewNode(String view) {
        return Commands.literal(view)
            .executes(ctx -> handleView(ctx.getSource(), view, false, 1))
            .then(Commands.literal("main")
                .executes(ctx -> handleView(ctx.getSource(), view, false, 1))
                .then(Commands.argument("page", IntegerArgumentType.integer(1, 50))
                    .executes(ctx -> handleView(ctx.getSource(), view, false,
                        IntegerArgumentType.getInteger(ctx, "page")))))
            .then(Commands.literal("worker")
                .executes(ctx -> handleView(ctx.getSource(), view, true, 1))
                .then(Commands.argument("page", IntegerArgumentType.integer(1, 50))
                    .executes(ctx -> handleView(ctx.getSource(), view, true,
                        IntegerArgumentType.getInteger(ctx, "page")))))
            .then(Commands.argument("page", IntegerArgumentType.integer(1, 50))
                .executes(ctx -> handleView(ctx.getSource(), view, false,
                    IntegerArgumentType.getInteger(ctx, "page"))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> nearNode() {
        return Commands.literal("near")
            .executes(ctx -> handleNear(ctx.getSource(), PrtsPerfGlowOverlay.DEFAULT_RADIUS, false))
            .then(Commands.literal("main")
                .executes(ctx -> handleNear(ctx.getSource(), PrtsPerfGlowOverlay.DEFAULT_RADIUS, false))
                .then(Commands.argument("radius", IntegerArgumentType.integer(
                        PrtsPerfGlowOverlay.MIN_RADIUS, PrtsPerfGlowOverlay.MAX_RADIUS))
                    .executes(ctx -> handleNear(ctx.getSource(),
                        IntegerArgumentType.getInteger(ctx, "radius"), false))))
            .then(Commands.literal("worker")
                .executes(ctx -> handleNear(ctx.getSource(), PrtsPerfGlowOverlay.DEFAULT_RADIUS, true))
                .then(Commands.argument("radius", IntegerArgumentType.integer(
                        PrtsPerfGlowOverlay.MIN_RADIUS, PrtsPerfGlowOverlay.MAX_RADIUS))
                    .executes(ctx -> handleNear(ctx.getSource(),
                        IntegerArgumentType.getInteger(ctx, "radius"), true))))
            .then(Commands.argument("radius", IntegerArgumentType.integer(
                    PrtsPerfGlowOverlay.MIN_RADIUS, PrtsPerfGlowOverlay.MAX_RADIUS))
                .executes(ctx -> handleNear(ctx.getSource(),
                    IntegerArgumentType.getInteger(ctx, "radius"), false))
                .then(Commands.argument("lane", StringArgumentType.word())
                    .executes(ctx -> handleNear(ctx.getSource(),
                        IntegerArgumentType.getInteger(ctx, "radius"),
                        "worker".equalsIgnoreCase(StringArgumentType.getString(ctx, "lane"))))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> glowNode() {
        return Commands.literal("glow")
            .executes(ctx -> handleGlow(ctx.getSource(), false, PrtsPerfGlowOverlay.DEFAULT_RADIUS))
            .then(Commands.literal("off")
                .executes(ctx -> handleGlowOff(ctx.getSource())))
            .then(Commands.literal("clear")
                .executes(ctx -> handleGlowOff(ctx.getSource())))
            .then(Commands.literal("main")
                .executes(ctx -> handleGlow(ctx.getSource(), false, PrtsPerfGlowOverlay.DEFAULT_RADIUS))
                .then(Commands.argument("radius", IntegerArgumentType.integer(
                        PrtsPerfGlowOverlay.MIN_RADIUS, PrtsPerfGlowOverlay.MAX_RADIUS))
                    .executes(ctx -> handleGlow(ctx.getSource(), false,
                        IntegerArgumentType.getInteger(ctx, "radius")))))
            .then(Commands.literal("worker")
                .executes(ctx -> handleGlow(ctx.getSource(), true, PrtsPerfGlowOverlay.DEFAULT_RADIUS))
                .then(Commands.argument("radius", IntegerArgumentType.integer(
                        PrtsPerfGlowOverlay.MIN_RADIUS, PrtsPerfGlowOverlay.MAX_RADIUS))
                    .executes(ctx -> handleGlow(ctx.getSource(), true,
                        IntegerArgumentType.getInteger(ctx, "radius")))))
            .then(Commands.argument("radius", IntegerArgumentType.integer(
                    PrtsPerfGlowOverlay.MIN_RADIUS, PrtsPerfGlowOverlay.MAX_RADIUS))
                .executes(ctx -> handleGlow(ctx.getSource(), false,
                    IntegerArgumentType.getInteger(ctx, "radius"))));
    }

    private static int handleDefault(CommandSourceStack source) {
        PrtsPerfSampler.PerfSnapshot snap = PrtsPerfSampler.latestSnapshot();
        if (snap != null && snap.ageSeconds() <= AUTO_RESCAN_STALE_SECONDS) {
            return sendComponents(source,
                PrtsPerfChatFormatter.formatSummary(snap, false, source.hasPermission(OP_LEVEL)));
        }
        return handleStart(source, PrtsPerfSampler.DEFAULT_DURATION_SECONDS);
    }

    private static int handleStart(CommandSourceStack source, int seconds) {
        boolean isOp = source.hasPermission(OP_LEVEL);
        String initiator = source.getTextName();
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayer();
        UUID playerUuid = player != null ? player.getUUID() : null;

        PrtsPerfSampler.StartOutcome outcome = PrtsPerfSampler.startSession(
            seconds, initiator, isOp, snap -> deliverSnapshot(server, playerUuid, isOp, snap));
        switch (outcome.status()) {
            case STARTED -> source.sendSuccess(() -> Component.literal(String.format(
                TAG + "§a已启动全服双口径采样 (§f%d秒§a)，完成后自动推送报告…",
                outcome.durationSeconds())), false);
            case ALREADY_RUNNING -> source.sendSuccess(() -> Component.literal(String.format(
                TAG + "§e当前已有采样进行中 (§fby %s§e，剩余 §f%d秒§e)，完成后会自动推送给你。",
                outcome.activeInitiator(), outcome.remainingSeconds())), false);
            case COOLDOWN -> {
                source.sendSuccess(() -> Component.literal(String.format(
                    TAG + "§e全局采样冷却中 (剩余 §f%d秒§e)，以下为最近一次缓存报告：",
                    outcome.remainingSeconds())), false);
                PrtsPerfSampler.PerfSnapshot snap = PrtsPerfSampler.latestSnapshot();
                if (snap != null) {
                    sendComponents(source, PrtsPerfChatFormatter.formatSummary(snap, false, isOp));
                }
            }
        }
        return 1;
    }

    private static int handleStop(CommandSourceStack source) {
        if (PrtsPerfSampler.abortSession()) {
            source.sendSuccess(() -> Component.literal(TAG + "§e已中止当前采样。"), false);
        } else {
            source.sendSuccess(() -> Component.literal(TAG + "§7当前没有正在进行的采样。"), false);
        }
        return 1;
    }

    private static int handleView(CommandSourceStack source, String view, boolean workerLane, int page) {
        PrtsPerfSampler.PerfSnapshot snap = requireSnapshot(source);
        if (snap == null) {
            return 1;
        }
        boolean isOp = source.hasPermission(OP_LEVEL);
        List<Component> lines = switch (view.toLowerCase(Locale.ROOT)) {
            case "chunks" -> PrtsPerfChatFormatter.formatChunks(snap, workerLane, page, isOp);
            case "blocks" -> PrtsPerfChatFormatter.formatBlocks(snap, workerLane, page, isOp);
            case "entities" -> PrtsPerfChatFormatter.formatEntities(snap, workerLane, page, isOp);
            case "types" -> PrtsPerfChatFormatter.formatTypes(snap, workerLane, page);
            default -> PrtsPerfChatFormatter.formatSummary(snap, workerLane, isOp);
        };
        return sendComponents(source, lines);
    }

    private static int handleNear(CommandSourceStack source, int radius, boolean workerLane) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendSuccess(() -> Component.literal(TAG + "§c/prts perf near 仅限玩家在游戏内使用。"), false);
            return 1;
        }
        PrtsPerfSampler.PerfSnapshot snap = requireSnapshot(source);
        if (snap == null) {
            return 1;
        }
        String worldId = PrtsPerfSampler.worldIdOf(player.serverLevel());
        return sendComponents(source, PrtsPerfChatFormatter.formatNear(
            snap, worldId, player.getBlockX(), player.getBlockY(), player.getBlockZ(),
            radius, workerLane, source.hasPermission(OP_LEVEL)));
    }

    private static int handleGlow(CommandSourceStack source, boolean workerLane, int radius) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendSuccess(() -> Component.literal(TAG + "§c/prts perf glow 仅限玩家在游戏内使用。"), false);
            return 1;
        }
        PrtsPerfSampler.PerfSnapshot snap = requireSnapshot(source);
        if (snap == null) {
            return 1;
        }
        int shown = PrtsPerfGlowOverlay.showForPlayer(player, snap, workerLane, radius);
        if (shown == 0) {
            source.sendSuccess(() -> Component.literal(
                TAG + "§a你周围 " + radius + " 格内暂无可高亮的热点机器或实体。"), false);
        } else {
            source.sendSuccess(() -> Component.literal(String.format(
                TAG + "§a已在周围 §f%d格 §a内标记 §f%d §a处热点 (§c红§6橙§e黄§a绿§7，%d秒后自动清除，输入 §b/prts perf glow off §7可立即关闭)。",
                radius, shown, PrtsPerfGlowOverlay.DURATION_SECONDS)), false);
        }
        return 1;
    }

    private static int handleGlowOff(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return 1;
        }
        boolean cleared = PrtsPerfGlowOverlay.clearForPlayer(player);
        source.sendSuccess(() -> Component.literal(
            cleared ? TAG + "§a已清除 3D 热点高亮框。" : TAG + "§7当前没有开启的 3D 高亮框。"), false);
        return 1;
    }

    @Nullable
    private static PrtsPerfSampler.PerfSnapshot requireSnapshot(CommandSourceStack source) {
        PrtsPerfSampler.PerfSnapshot snap = PrtsPerfSampler.latestSnapshot();
        if (snap != null) {
            return snap;
        }
        if (PrtsPerfSampler.isActive()) {
            source.sendSuccess(() -> Component.literal(String.format(
                TAG + "§e正在采样中 (剩余 §f%d秒§e)，请稍候…", PrtsPerfSampler.remainingSeconds())), false);
        } else {
            source.sendSuccess(() -> Component.literal(
                TAG + "§7暂无采样数据，请先执行 §b/prts perf start §7发起一次采样。"), false);
        }
        return null;
    }

    private static void deliverSnapshot(@Nullable MinecraftServer server, @Nullable UUID playerUuid,
                                        boolean isOp, PrtsPerfSampler.PerfSnapshot snap) {
        if (server == null) {
            return;
        }
        if (playerUuid != null) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
            if (player != null && !player.hasDisconnected()) {
                for (Component c : PrtsPerfChatFormatter.formatSummary(snap, false, isOp)) {
                    player.sendSystemMessage(c);
                }
            }
            return;
        }
        CommandSourceStack console = server.createCommandSourceStack();
        sendComponents(console, PrtsPerfChatFormatter.formatSummary(snap, false, true));
    }

    private static int sendUsage(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(TAG + "§f§l性能占用查看命令:"), false);
        source.sendSuccess(() -> Component.literal("  §b/prts perf §7- 查看最近报告（无缓存时自动采样10秒）"), false);
        source.sendSuccess(() -> Component.literal("  §b/prts perf start [5-30] §7- 发起全服双口径采样（主线程+Worker）"), false);
        source.sendSuccess(() -> Component.literal("  §b/prts perf chunks|blocks|entities|types [main|worker] [页] §7- 查看分项榜单"), false);
        source.sendSuccess(() -> Component.literal("  §b/prts perf near [半径] [main|worker] §7- 查看自己周边热点"), false);
        source.sendSuccess(() -> Component.literal("  §b/prts perf glow [main|worker|off] [半径] §7- 3D红黄绿发光框+悬浮耗时（零客户端模组）"), false);
        return 1;
    }

    private static int sendComponents(CommandSourceStack source, List<Component> lines) {
        for (Component line : lines) {
            source.sendSuccess(() -> line, false);
        }
        return 1;
    }
}
