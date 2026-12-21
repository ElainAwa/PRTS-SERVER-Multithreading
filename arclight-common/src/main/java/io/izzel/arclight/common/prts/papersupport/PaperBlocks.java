/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.block.BlockSoundGroup;
import io.izzel.arclight.common.bridge.core.world.level.block.BlockBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.bukkit.SoundGroup;
import org.bukkit.block.Biome;
import org.bukkit.craftbukkit.v.CraftSoundGroup;
import org.bukkit.craftbukkit.v.block.CraftBlock;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;

public final class PaperBlocks {

    private PaperBlocks() {
    }

    public static boolean breakNaturally(CraftBlock block, boolean triggerEffect, boolean dropExperience) {
        return breakNaturally(block, null, triggerEffect, dropExperience);
    }

    public static boolean breakNaturally(
            CraftBlock block,
            ItemStack item,
            boolean triggerEffect,
            boolean dropExperience
    ) {
        if (!triggerEffect && !dropExperience) {
            return item == null ? block.breakNaturally() : block.breakNaturally(item);
        }
        BlockState state = block.getNMS();
        Block nmsBlock = state.getBlock();
        net.minecraft.world.item.ItemStack nmsItem = CraftItemStack.asNMSCopy(item);
        ServerLevel level = block.getCraftWorld().getHandle();
        BlockPos pos = block.getPosition();
        boolean result = false;
        if (nmsBlock != Blocks.AIR && (item == null || !state.requiresCorrectToolForDrops()
                || nmsItem.isCorrectToolForDrops(state))) {
            Block.dropResources(state, level, pos, level.getBlockEntity(pos), null, nmsItem);
            if (triggerEffect) {
                if (nmsBlock instanceof BaseFireBlock) {
                    level.levelEvent(LevelEvent.SOUND_EXTINGUISH_FIRE, pos, 0);
                } else {
                    level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
                }
            }
            if (dropExperience) {
                int exp = ((BlockBridge) nmsBlock).bridge$getExpDrop(state, level, pos, nmsItem);
                if (exp > 0) {
                    PaperExperienceOrbSpawns.award(
                        level,
                        Vec3.atCenterOf(pos),
                        exp,
                        org.bukkit.entity.ExperienceOrb.SpawnReason.BLOCK_BREAK,
                        null,
                        null);
                }
            }
            result = true;
        }
        return level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3) && result;
    }

    public static void fluidTick(CraftBlock block) {
        ServerLevel level = block.getCraftWorld().getHandle();
        BlockPos pos = block.getPosition();
        level.getFluidState(pos).tick(level, pos);
    }

    public static SoundGroup blockSoundGroup(CraftBlock block) {
        return CraftSoundGroup.getSoundGroup(block.getNMS().getSoundType());
    }

    public static Biome computedBiome(CraftBlock block) {
        return block.getWorld().getComputedBiome(block.getX(), block.getY(), block.getZ());
    }

    public static BlockSoundGroup soundGroup(CraftBlock block) {
        return new PaperBlockSoundGroup(block.getNMS().getBlock().defaultBlockState().getSoundType());
    }

    public static org.bukkit.block.BlockState state(CraftBlock block, boolean useSnapshot) {
        // CraftBlockStates on this tree only builds snapshot states, including when a live state is requested.
        return block.getState();
    }

    public static boolean isBuildable(CraftBlock block) {
        return block.getNMS().isSolid();
    }

    public static boolean isBurnable(CraftBlock block) {
        return block.getNMS().ignitedByLava();
    }

    public static boolean isCollidable(CraftBlock block) {
        ServerLevel level = block.getCraftWorld().getHandle();
        return !block.getNMS().getCollisionShape(level, block.getPosition()).isEmpty();
    }

    public static boolean isReplaceable(CraftBlock block) {
        return block.getNMS().canBeReplaced();
    }

    public static boolean isSolid(CraftBlock block) {
        return block.getNMS().blocksMotion();
    }

    public static boolean isValidTool(CraftBlock block, ItemStack item) {
        return !block.getDrops(item).isEmpty();
    }

    public static void randomTick(CraftBlock block) {
        ServerLevel level = block.getCraftWorld().getHandle();
        block.getNMS().randomTick(level, block.getPosition(), level.random);
    }

    public static void tick(CraftBlock block) {
        ServerLevel level = block.getCraftWorld().getHandle();
        block.getNMS().tick(level, block.getPosition(), level.random);
    }
}
