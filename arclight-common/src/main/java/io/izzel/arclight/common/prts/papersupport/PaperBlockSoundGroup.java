/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.block.BlockSoundGroup;
import net.minecraft.world.level.block.SoundType;
import org.bukkit.Sound;
import org.bukkit.craftbukkit.v.CraftSound;

final class PaperBlockSoundGroup implements BlockSoundGroup {

    private final SoundType soundType;

    PaperBlockSoundGroup(SoundType soundType) {
        this.soundType = soundType;
    }

    @Override
    public Sound getBreakSound() {
        return CraftSound.minecraftToBukkit(this.soundType.getBreakSound());
    }

    @Override
    public Sound getStepSound() {
        return CraftSound.minecraftToBukkit(this.soundType.getStepSound());
    }

    @Override
    public Sound getPlaceSound() {
        return CraftSound.minecraftToBukkit(this.soundType.getPlaceSound());
    }

    @Override
    public Sound getHitSound() {
        return CraftSound.minecraftToBukkit(this.soundType.getHitSound());
    }

    @Override
    public Sound getFallSound() {
        return CraftSound.minecraftToBukkit(this.soundType.getFallSound());
    }
}
