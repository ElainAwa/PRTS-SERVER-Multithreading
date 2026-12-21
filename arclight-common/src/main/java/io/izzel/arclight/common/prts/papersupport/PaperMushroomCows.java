/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.animal.MushroomCowBridge;
import io.papermc.paper.potion.SuspiciousEffectEntry;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import org.bukkit.craftbukkit.v.entity.CraftMushroomCow;
import org.bukkit.craftbukkit.v.potion.CraftPotionEffectType;
import java.util.ArrayList;
import java.util.List;

public final class PaperMushroomCows {

    private PaperMushroomCows() {
    }

    public static boolean addEffectToNextStew(CraftMushroomCow cow, SuspiciousEffectEntry entry, boolean overwrite) {
        Preconditions.checkArgument(entry != null, "SuspiciousEffectEntry cannot be null");
        if (!overwrite && cow.hasEffectForNextStew(entry.effect())) {
            return false;
        }
        MushroomCowBridge handle = handle(cow);
        SuspiciousStewEffects stewEffects = handle.bridge$getStewEffects();
        if (stewEffects == null) {
            stewEffects = SuspiciousStewEffects.EMPTY;
        }
        cow.removeEffectFromNextStew(entry.effect());
        handle.bridge$setStewEffects(stewEffects.withEffectAdded(new SuspiciousStewEffects.Entry(
            CraftPotionEffectType.bukkitToMinecraftHolder(entry.effect()),
            entry.duration()
        )));
        return true;
    }

    public static List<SuspiciousEffectEntry> getStewEffects(CraftMushroomCow cow) {
        SuspiciousStewEffects stewEffects = handle(cow).bridge$getStewEffects();
        if (stewEffects == null) {
            return List.of();
        }
        List<SuspiciousEffectEntry> entries = new ArrayList<>(stewEffects.effects().size());
        for (SuspiciousStewEffects.Entry effect : stewEffects.effects()) {
            entries.add(SuspiciousEffectEntry.create(
                CraftPotionEffectType.minecraftHolderToBukkit(effect.effect()),
                effect.duration()
            ));
        }
        return List.copyOf(entries);
    }

    public static void setStewEffects(CraftMushroomCow cow, List<SuspiciousEffectEntry> effects) {
        if (effects.isEmpty()) {
            handle(cow).bridge$setStewEffects(null);
            return;
        }
        List<SuspiciousStewEffects.Entry> entries = new ArrayList<>(effects.size());
        for (SuspiciousEffectEntry effect : effects) {
            entries.add(new SuspiciousStewEffects.Entry(
                CraftPotionEffectType.bukkitToMinecraftHolder(effect.effect()),
                effect.duration()
            ));
        }
        handle(cow).bridge$setStewEffects(new SuspiciousStewEffects(entries));
    }

    private static MushroomCowBridge handle(CraftMushroomCow cow) {
        return (MushroomCowBridge) cow.getHandle();
    }
}
