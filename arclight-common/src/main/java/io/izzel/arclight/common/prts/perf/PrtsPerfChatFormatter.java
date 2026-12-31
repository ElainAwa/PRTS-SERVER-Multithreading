/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.perf;

import io.izzel.arclight.common.prts.support.PrtsPerfSampler;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Formats {@link PrtsPerfSampler.PerfSnapshot} views into interactive chat components with
 * clickable navigation tabs, hover details, and coordinate teleport or copy actions.
 */
public final class PrtsPerfChatFormatter {

    private static final int PAGE_SIZE = 10;

    private PrtsPerfChatFormatter() {
    }

    public static List<Component> formatSummary(PrtsPerfSampler.PerfSnapshot snap,
                                                boolean workerLane, boolean isOp) {
        List<Component> out = new ArrayList<>();
        int ticks = Math.max(1, snap.sampledTicks());
        String laneLabel = workerLane ? "§bWorker 多核排序" : "§6主线程(TPS)排序";

        out.add(header("性能总览", snap, laneLabel));
        out.add(Component.literal(String.format(
            "§7窗口: §f%d ticks §8| §7TPS: %s%.1f §8| §7MSPT: §f%.1f§7 / p95 §f%.1f§7 / max §f%.1f ms",
            ticks, tpsColor(snap.tps()), snap.tps(), snap.avgMspt(), snap.p95Mspt(), snap.maxMspt())));

        // Phase breakdown on main & worker lanes.
        out.add(Component.literal("§e▸ 阶段耗时 (主线程 / Worker累计):"));
        double mainPhaseSum = 0.0;
        for (PrtsPerfSampler.PhaseEntry p : snap.phases()) {
            double mainMs = p.mainMsPerTick(ticks);
            double workerMs = p.workerMsPerTick(ticks);
            mainPhaseSum += mainMs;
            if (mainMs < 0.01 && workerMs < 0.01) {
                continue;
            }
            out.add(Component.literal(String.format(
                "  §7%-20s §6M: %5.2f ms/t  §bW: %5.2f ms/t  §8(max M %.1f ms)",
                p.phase().displayName(), mainMs, workerMs, p.maxMainNanos() / 1_000_000.0)));
        }
        double otherMain = Math.max(0.0, snap.avgMspt() - mainPhaseSum);
        out.add(Component.literal(String.format(
            "  §7%-20s §6M: %5.2f ms/t  §8(全局事件/网络/其他)", "Other/Events", otherMain)));

        // Top 3 chunks preview.
        List<PrtsPerfSampler.ChunkEntry> chunks = sortChunks(snap.chunks(), workerLane);
        if (!chunks.isEmpty()) {
            out.add(Component.literal("§e▸ Top 3 热点区块:"));
            for (int i = 0; i < Math.min(3, chunks.size()); i++) {
                out.add(formatChunkLine(i + 1, chunks.get(i), ticks, workerLane, isOp));
            }
        }

        // Top 3 blocks preview.
        List<PrtsPerfSampler.BlockEntry> blocks = sortBlocks(snap.blocks(), workerLane);
        if (!blocks.isEmpty()) {
            out.add(Component.literal("§e▸ Top 3 热点机器/方块实体:"));
            for (int i = 0; i < Math.min(3, blocks.size()); i++) {
                out.add(formatBlockLine(i + 1, blocks.get(i), ticks, workerLane, isOp));
            }
        }

        // Top 3 entity clusters preview.
        List<PrtsPerfSampler.EntityGroupEntry> groups = sortEntityGroups(snap.entityGroups(), workerLane);
        if (!groups.isEmpty()) {
            out.add(Component.literal("§e▸ Top 3 热点实体群:"));
            for (int i = 0; i < Math.min(3, groups.size()); i++) {
                out.add(formatEntityGroupLine(i + 1, groups.get(i), ticks, workerLane, isOp));
            }
        }

        if (snap.overflowBeCalls() > 0L || snap.overflowEntityCalls() > 0L) {
            out.add(Component.literal(String.format(
                "§8(注: 采样桶有界保护触发 overflow: BE=%d, Entity=%d)",
                snap.overflowBeCalls(), snap.overflowEntityCalls())));
        }
        out.add(navBar("summary", workerLane));
        return out;
    }

    public static List<Component> formatChunks(PrtsPerfSampler.PerfSnapshot snap,
                                               boolean workerLane, int page, boolean isOp) {
        List<PrtsPerfSampler.ChunkEntry> list = sortChunks(snap.chunks(), workerLane);
        int ticks = Math.max(1, snap.sampledTicks());
        return formatPaged("热点区块榜", "chunks", snap, list, page, workerLane,
            (rank, item) -> formatChunkLine(rank, item, ticks, workerLane, isOp));
    }

    public static List<Component> formatBlocks(PrtsPerfSampler.PerfSnapshot snap,
                                               boolean workerLane, int page, boolean isOp) {
        List<PrtsPerfSampler.BlockEntry> list = sortBlocks(snap.blocks(), workerLane);
        int ticks = Math.max(1, snap.sampledTicks());
        return formatPaged("热点机器/方块实体榜", "blocks", snap, list, page, workerLane,
            (rank, item) -> formatBlockLine(rank, item, ticks, workerLane, isOp));
    }

    public static List<Component> formatEntities(PrtsPerfSampler.PerfSnapshot snap,
                                                 boolean workerLane, int page, boolean isOp) {
        List<PrtsPerfSampler.EntityGroupEntry> list = sortEntityGroups(snap.entityGroups(), workerLane);
        int ticks = Math.max(1, snap.sampledTicks());
        List<Component> out = formatPaged("热点实体群榜 (按区块+类型聚合)", "entities", snap, list, page,
            workerLane, (rank, item) -> formatEntityGroupLine(rank, item, ticks, workerLane, isOp));

        if (page <= 1 && !snap.heavyEntities().isEmpty()) {
            List<PrtsPerfSampler.HeavyEntityEntry> heavy = new ArrayList<>(snap.heavyEntities());
            heavy.sort(Comparator.comparingLong((PrtsPerfSampler.HeavyEntityEntry e) -> e.sortKey(workerLane))
                .reversed());
            int insertIdx = Math.max(0, out.size() - 1);
            List<Component> extra = new ArrayList<>();
            extra.add(Component.literal("§e▸ 重型单体实体 Top 5 (单次≥30μs):"));
            for (int i = 0; i < Math.min(5, heavy.size()); i++) {
                PrtsPerfSampler.HeavyEntityEntry h = heavy.get(i);
                double primary = workerLane ? h.workerUsPerTick(ticks) : h.mainUsPerTick(ticks);
                String color = PrtsPerfGlowOverlay.colorCodeForCost(primary);
                MutableComponent line = Component.literal(String.format(
                    "  §7%d. %s%.1f μs/t §8(max %.0fμs) §f%s ",
                    i + 1, color, primary, h.maxUs(), PrtsPerfGlowOverlay.shortTypeName(h.typeName())));
                line.append(coordBadge(h.worldId(), h.x(), h.y(), h.z(), isOp,
                    String.format("类型: %s\n维度: %s\n主线程: %.1f μs/t\nWorker: %.1f μs/t\n峰值: %.1f μs",
                        h.typeName(), shortDim(h.worldId()), h.mainUsPerTick(ticks),
                        h.workerUsPerTick(ticks), h.maxUs())));
                extra.add(line);
            }
            out.addAll(insertIdx, extra);
        }
        return out;
    }

    public static List<Component> formatTypes(PrtsPerfSampler.PerfSnapshot snap,
                                              boolean workerLane, int page) {
        List<PrtsPerfSampler.TypeEntry> list = new ArrayList<>(snap.types());
        list.sort(Comparator.comparingLong((PrtsPerfSampler.TypeEntry t) -> t.sortKey(workerLane))
            .reversed());
        int ticks = Math.max(1, snap.sampledTicks());
        return formatPaged("全服类型汇总榜", "types", snap, list, page, workerLane, (rank, t) -> {
            double mainUs = t.mainUsPerTick(ticks);
            double workerUs = t.workerUsPerTick(ticks);
            double primary = workerLane ? workerUs : mainUs;
            String color = PrtsPerfGlowOverlay.colorCodeForCost(primary);
            String catBadge = "BE".equals(t.category()) ? "§e[BE]" : "§d[ENT]";
            MutableComponent line = Component.literal(String.format(
                "§7%2d. %s %s%.1f μs/t §8(M:%.1f W:%.1f) §f%s §7(%.0f次/t)",
                rank, catBadge, color, primary, mainUs, workerUs,
                PrtsPerfGlowOverlay.shortTypeName(t.typeName()), t.calls() / (double) ticks));
            line.withStyle(Style.EMPTY.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal(String.format(
                    "完整ID: %s\n主线程: %.1f μs/t\nWorker: %.1f μs/t\n单次峰值: %.1f μs\n独立位置/区块数: %d",
                    t.typeName(), mainUs, workerUs, t.maxNanos() / 1_000.0, t.uniqueLocations())))));
            return line;
        });
    }

    public static List<Component> formatNear(PrtsPerfSampler.PerfSnapshot snap, String worldId,
                                             int px, int py, int pz, int radius,
                                             boolean workerLane, boolean isOp) {
        List<Component> out = new ArrayList<>();
        int ticks = Math.max(1, snap.sampledTicks());
        long maxDistSq = (long) radius * radius;
        String laneLabel = workerLane ? "§bWorker 多核排序" : "§6主线程(TPS)排序";
        out.add(header("周边 " + radius + " 格热点", snap, laneLabel));

        List<PrtsPerfSampler.BlockEntry> nearBlocks = new ArrayList<>();
        for (PrtsPerfSampler.BlockEntry b : snap.blocks()) {
            if (worldId.equals(b.worldId()) && distSq(b.x() - px, b.y() - py, b.z() - pz) <= maxDistSq) {
                nearBlocks.add(b);
            }
        }
        nearBlocks.sort(Comparator.comparingLong((PrtsPerfSampler.BlockEntry b) -> b.sortKey(workerLane))
            .reversed());

        List<PrtsPerfSampler.EntityGroupEntry> nearGroups = new ArrayList<>();
        for (PrtsPerfSampler.EntityGroupEntry g : snap.entityGroups()) {
            if (worldId.equals(g.worldId())
                    && distSq(g.sampleX() - px, g.sampleY() - py, g.sampleZ() - pz) <= maxDistSq) {
                nearGroups.add(g);
            }
        }
        nearGroups.sort(Comparator.comparingLong((PrtsPerfSampler.EntityGroupEntry g) -> g.sortKey(workerLane))
            .reversed());

        if (nearBlocks.isEmpty() && nearGroups.isEmpty()) {
            out.add(Component.literal("§a你周围 " + radius + " 格内暂无显著耗时机器或实体。"));
        } else {
            if (!nearBlocks.isEmpty()) {
                out.add(Component.literal("§e▸ 周边机器 Top " + Math.min(8, nearBlocks.size()) + ":"));
                for (int i = 0; i < Math.min(8, nearBlocks.size()); i++) {
                    out.add(formatBlockLine(i + 1, nearBlocks.get(i), ticks, workerLane, isOp));
                }
            }
            if (!nearGroups.isEmpty()) {
                out.add(Component.literal("§e▸ 周边实体群 Top " + Math.min(5, nearGroups.size()) + ":"));
                for (int i = 0; i < Math.min(5, nearGroups.size()); i++) {
                    out.add(formatEntityGroupLine(i + 1, nearGroups.get(i), ticks, workerLane, isOp));
                }
            }
        }
        out.add(navBar("near", workerLane));
        return out;
    }

    @FunctionalInterface
    private interface LineRenderer<T> {
        Component render(int rank, T item);
    }

    private static <T> List<Component> formatPaged(String title, String subcmd,
                                                   PrtsPerfSampler.PerfSnapshot snap,
                                                   List<T> items, int requestedPage,
                                                   boolean workerLane, LineRenderer<T> renderer) {
        List<Component> out = new ArrayList<>();
        String laneLabel = workerLane ? "§bWorker 多核排序" : "§6主线程(TPS)排序";
        int totalPages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(1, Math.min(totalPages, requestedPage));
        out.add(header(title + " (" + page + "/" + totalPages + ")", snap, laneLabel));
        if (items.isEmpty()) {
            out.add(Component.literal("§7当前采样窗口内无数据。"));
        } else {
            int start = (page - 1) * PAGE_SIZE;
            int end = Math.min(items.size(), start + PAGE_SIZE);
            for (int i = start; i < end; i++) {
                out.add(renderer.render(i + 1, items.get(i)));
            }
        }
        String laneArg = workerLane ? "worker" : "main";
        MutableComponent footer = navBar(subcmd, workerLane);
        if (totalPages > 1) {
            footer.append(Component.literal(" §8| "));
            if (page > 1) {
                footer.append(clickButton("[上一页]", "/prts perf " + subcmd + " " + laneArg + " " + (page - 1),
                    ChatFormatting.AQUA, "翻到第 " + (page - 1) + " 页"));
                footer.append(Component.literal(" "));
            }
            if (page < totalPages) {
                footer.append(clickButton("[下一页]", "/prts perf " + subcmd + " " + laneArg + " " + (page + 1),
                    ChatFormatting.AQUA, "翻到第 " + (page + 1) + " 页"));
            }
        }
        out.add(footer);
        return out;
    }

    private static Component header(String title, PrtsPerfSampler.PerfSnapshot snap, String laneLabel) {
        return Component.literal(String.format(
            "§b[PRTS Perf] §f§l%s §8| %s §8| §7%ds前 by %s",
            title, laneLabel, snap.ageSeconds(), snap.initiator()));
    }

    private static Component formatChunkLine(int rank, PrtsPerfSampler.ChunkEntry c, int ticks,
                                             boolean workerLane, boolean isOp) {
        double mainUs = c.mainUsPerTick(ticks);
        double workerUs = c.workerUsPerTick(ticks);
        double primary = workerLane ? workerUs : mainUs;
        String color = PrtsPerfGlowOverlay.colorCodeForCost(primary);
        MutableComponent line = Component.literal(String.format(
            "§7%2d. %s%6.1f μs/t §8(M:%.0f W:%.0f) §f[%s] ",
            rank, color, primary, mainUs, workerUs, shortDim(c.worldId())));
        line.append(coordBadge(c.worldId(), c.centerX(), 80, c.centerZ(), isOp,
            String.format("区块: [%d, %d] (%s)\n主线程: %.1f μs/t\nWorker: %.1f μs/t\n机器数: %d | 平均实体数: %.1f\n头号来源: %s",
                c.chunkX(), c.chunkZ(), shortDim(c.worldId()), mainUs, workerUs,
                c.blockEntityCount(), c.avgEntityCount(), c.topContributor())));
        line.append(Component.literal(String.format(
            " §7BE:%d Ent:%.0f §8(%s)",
            c.blockEntityCount(), c.avgEntityCount(), PrtsPerfGlowOverlay.shortTypeName(c.topContributor()))));
        return line;
    }

    private static Component formatBlockLine(int rank, PrtsPerfSampler.BlockEntry b, int ticks,
                                             boolean workerLane, boolean isOp) {
        double mainUs = b.mainUsPerTick(ticks);
        double workerUs = b.workerUsPerTick(ticks);
        double primary = workerLane ? workerUs : mainUs;
        String color = PrtsPerfGlowOverlay.colorCodeForCost(primary);
        String laneTag = b.mainNanos() >= b.workerNanos() ? "§6[M]" : "§b[W]";
        MutableComponent line = Component.literal(String.format(
            "§7%2d. %s %s%6.1f μs/t §f%s ",
            rank, laneTag, color, primary, PrtsPerfGlowOverlay.shortTypeName(b.typeName())));
        line.append(coordBadge(b.worldId(), b.x(), b.y(), b.z(), isOp,
            String.format("方块实体: %s\n维度: %s\n坐标: %d, %d, %d\n主线程: %.1f μs/t\nWorker: %.1f μs/t\n单次峰值: %.1f μs",
                b.typeName(), shortDim(b.worldId()), b.x(), b.y(), b.z(), mainUs, workerUs, b.maxUs())));
        return line;
    }

    private static Component formatEntityGroupLine(int rank, PrtsPerfSampler.EntityGroupEntry g,
                                                   int ticks, boolean workerLane, boolean isOp) {
        double mainUs = g.mainUsPerTick(ticks);
        double workerUs = g.workerUsPerTick(ticks);
        double primary = workerLane ? workerUs : mainUs;
        String color = PrtsPerfGlowOverlay.colorCodeForCost(primary);
        String laneTag = g.mainNanos() >= g.workerNanos() ? "§6[M]" : "§b[W]";
        double avgCnt = g.avgCountPerTick(ticks);
        MutableComponent line = Component.literal(String.format(
            "§7%2d. %s %s%6.1f μs/t §f%s §7x%.0f ",
            rank, laneTag, color, primary, PrtsPerfGlowOverlay.shortTypeName(g.typeName()), avgCnt));
        line.append(coordBadge(g.worldId(), g.sampleX(), g.sampleY(), g.sampleZ(), isOp,
            String.format("实体类型: %s\n维度: %s | 区块: [%d, %d]\n平均数量: %.1f / tick\n主线程: %.1f μs/t\nWorker: %.1f μs/t\n单次峰值: %.1f μs",
                g.typeName(), shortDim(g.worldId()), g.chunkX(), g.chunkZ(),
                avgCnt, mainUs, workerUs, g.maxNanos() / 1_000.0)));
        return line;
    }

    private static Component coordBadge(String worldId, int x, int y, int z, boolean isOp,
                                        String hoverText) {
        String label = String.format("(%d, %d, %d)", x, y, z);
        Style style = Style.EMPTY
            .withColor(ChatFormatting.AQUA)
            .withUnderlined(true)
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                Component.literal(hoverText + (isOp ? "\n§a点击传送到此位置" : "\n§7点击复制坐标"))));
        if (isOp) {
            String tp = String.format("/execute in %s run tp @s %d %d %d", worldId, x, y, z);
            style = style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, tp));
        } else {
            style = style.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD,
                x + " " + y + " " + z));
        }
        return Component.literal(label).withStyle(style);
    }

    private static MutableComponent navBar(String activeView, boolean workerLane) {
        String laneArg = workerLane ? "worker" : "main";
        String flipLane = workerLane ? "main" : "worker";
        MutableComponent bar = Component.literal("§8▸ ");
        bar.append(tabButton("总览", "summary", activeView, laneArg)).append(" ");
        bar.append(tabButton("区块", "chunks", activeView, laneArg)).append(" ");
        bar.append(tabButton("机器", "blocks", activeView, laneArg)).append(" ");
        bar.append(tabButton("实体", "entities", activeView, laneArg)).append(" ");
        bar.append(tabButton("类型", "types", activeView, laneArg)).append(" ");
        bar.append(tabButton("附近", "near", activeView, laneArg)).append(" ");
        bar.append(clickButton("[3D高亮]", "/prts perf glow " + laneArg, ChatFormatting.LIGHT_PURPLE,
            "在周围64格显示红黄绿发光框+悬浮耗时 (30秒)")).append(" ");
        bar.append(clickButton(workerLane ? "[切主线程]" : "[切Worker]",
            "/prts perf " + activeView + " " + flipLane,
            workerLane ? ChatFormatting.GOLD : ChatFormatting.AQUA,
            workerLane ? "切换为主线程(TPS)耗时排序" : "切换为Worker多核累计CPU排序"));
        return bar;
    }

    private static Component tabButton(String label, String view, String activeView, String laneArg) {
        boolean selected = view.equals(activeView);
        return clickButton("[" + label + "]", "/prts perf " + view + " " + laneArg,
            selected ? ChatFormatting.GREEN : ChatFormatting.GRAY, "查看" + label);
    }

    private static Component clickButton(String label, String cmd, ChatFormatting color, String hover) {
        return Component.literal(label).withStyle(Style.EMPTY
            .withColor(color)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(hover))));
    }

    private static List<PrtsPerfSampler.ChunkEntry> sortChunks(List<PrtsPerfSampler.ChunkEntry> src,
                                                               boolean workerLane) {
        List<PrtsPerfSampler.ChunkEntry> list = new ArrayList<>(src);
        list.sort(Comparator.comparingLong((PrtsPerfSampler.ChunkEntry c) -> c.sortKey(workerLane))
            .reversed());
        return list;
    }

    private static List<PrtsPerfSampler.BlockEntry> sortBlocks(List<PrtsPerfSampler.BlockEntry> src,
                                                               boolean workerLane) {
        List<PrtsPerfSampler.BlockEntry> list = new ArrayList<>(src);
        list.sort(Comparator.comparingLong((PrtsPerfSampler.BlockEntry b) -> b.sortKey(workerLane))
            .reversed());
        return list;
    }

    private static List<PrtsPerfSampler.EntityGroupEntry> sortEntityGroups(
            List<PrtsPerfSampler.EntityGroupEntry> src, boolean workerLane) {
        List<PrtsPerfSampler.EntityGroupEntry> list = new ArrayList<>(src);
        list.sort(Comparator.comparingLong((PrtsPerfSampler.EntityGroupEntry g) -> g.sortKey(workerLane))
            .reversed());
        return list;
    }

    private static String shortDim(String worldId) {
        if (worldId == null) {
            return "unknown";
        }
        return worldId.startsWith("minecraft:") ? worldId.substring("minecraft:".length()) : worldId;
    }

    private static String tpsColor(double tps) {
        if (tps >= 19.0) {
            return "§a";
        }
        if (tps >= 15.0) {
            return "§e";
        }
        return "§c";
    }

    private static long distSq(int dx, int dy, int dz) {
        return (long) dx * dx + (long) dy * dy + (long) dz * dz;
    }
}
