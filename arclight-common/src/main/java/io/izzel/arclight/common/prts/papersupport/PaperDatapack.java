/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.mod.server.ArclightServer;
import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.datapack.DatapackSource;
import net.kyori.adventure.text.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import org.bukkit.FeatureFlag;
import org.bukkit.craftbukkit.v.CraftFeatureFlag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PaperDatapack implements Datapack {

    private final Pack pack;
    private final boolean enabled;

    PaperDatapack(Pack pack, boolean enabled) {
        this.pack = pack;
        this.enabled = enabled;
    }

    @Override
    public String getName() {
        return this.pack.getId();
    }

    @Override
    public Component getTitle() {
        return PaperAdventure.toAdventure(this.pack.getTitle());
    }

    @Override
    public Component getDescription() {
        return PaperAdventure.toAdventure(this.pack.getDescription());
    }

    @Override
    public boolean isRequired() {
        return this.pack.isRequired();
    }

    @Override
    public Compatibility getCompatibility() {
        PackCompatibility compatibility = this.pack.getCompatibility();
        if (compatibility == PackCompatibility.TOO_OLD) {
            return Compatibility.TOO_OLD;
        }
        if (compatibility == PackCompatibility.TOO_NEW) {
            return Compatibility.TOO_NEW;
        }
        return Compatibility.COMPATIBLE;
    }

    @Override
    public Set<FeatureFlag> getRequiredFeatures() {
        Set<FeatureFlag> flags = new HashSet<>();
        for (CraftFeatureFlag flag : CraftFeatureFlag.getFromNMS(this.pack.getRequestedFeatures())) {
            flags.add(flag);
        }
        return flags;
    }

    @Override
    public boolean isEnabled() {
        return this.enabled;
    }

    @Override
    public void setEnabled(boolean enabled) {
        MinecraftServer server = ArclightServer.getMinecraftServer();
        List<Pack> enabledPacks = new ArrayList<>(server.getPackRepository().getSelectedPacks());
        Pack packToChange = server.getPackRepository().getPack(this.getName());
        if (packToChange == null) {
            throw new IllegalStateException("Cannot toggle state of pack that doesn't exist: " + this.getName());
        }
        if (enabled == enabledPacks.contains(packToChange)) {
            return;
        }
        if (enabled) {
            packToChange.getDefaultPosition().insert(enabledPacks, packToChange, Pack::selectionConfig, false);
        } else {
            enabledPacks.remove(packToChange);
        }
        server.reloadResources(enabledPacks.stream().map(Pack::getId).toList());
    }

    @Override
    public DatapackSource getSource() {
        PackSource source = this.pack.getPackSource();
        if (source == PackSource.BUILT_IN) {
            return DatapackSource.BUILT_IN;
        }
        if (source == PackSource.FEATURE) {
            return DatapackSource.FEATURE;
        }
        if (source == PackSource.WORLD) {
            return DatapackSource.WORLD;
        }
        if (source == PackSource.SERVER) {
            return DatapackSource.SERVER;
        }
        return DatapackSource.DEFAULT;
    }

    @Override
    public Component computeDisplayName() {
        return PaperAdventure.toAdventure(this.pack.getChatLink(this.enabled));
    }
}
