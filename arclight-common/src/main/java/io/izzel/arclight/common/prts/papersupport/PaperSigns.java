/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.block.sign.Side;
import org.bukkit.craftbukkit.v.block.sign.CraftSignSide;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class PaperSigns {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private PaperSigns() {
    }

    public static List<Component> lines(CraftSignSide front) {
        List<Component> lines = new ArrayList<>();
        for (String line : front.getLines()) {
            lines.add(LEGACY.deserialize(line == null ? "" : line));
        }
        return lines;
    }

    public static Component line(CraftSignSide front, int index) {
        String line = front.getLine(index);
        return LEGACY.deserialize(line == null ? "" : line);
    }

    public static void line(CraftSignSide front, int index, Component line) {
        front.setLine(index, LEGACY.serialize(line == null ? Component.empty() : line));
    }

    public static UUID getAllowedEditorUniqueId(SignBlockEntity tile) {
        return tile.getPlayerWhoMayEdit();
    }

    public static void setAllowedEditorUniqueId(SignBlockEntity tile, UUID uuid) {
        tile.setAllowedPlayerEditor(uuid);
    }

    public static Side getInteractableSideFor(SignBlockEntity snapshot, double x, double z) {
        return isFacingFrontText(snapshot, x, z) ? Side.FRONT : Side.BACK;
    }

    private static boolean isFacingFrontText(SignBlockEntity sign, double x, double z) {
        BlockState state = sign.getBlockState();
        if (!(state.getBlock() instanceof SignBlock signBlock)) {
            return false;
        }
        BlockPos pos = sign.getBlockPos();
        Vec3 center = signBlock.getSignHitboxCenterPosition(state);
        double dx = x - (pos.getX() + center.x);
        double dz = z - (pos.getZ() + center.z);
        float angle = (float) (Mth.atan2(dz, dx) * 57.2957763671875D) - 90.0F;
        return Mth.degreesDifferenceAbs(signBlock.getYRotationDegrees(state), angle) <= 90.0F;
    }
}
