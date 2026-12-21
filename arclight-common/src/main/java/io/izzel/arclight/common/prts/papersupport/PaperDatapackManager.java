/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.datapack.DatapackManager;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Reads the server pack repository for Paper datapack queries.
 */
public final class PaperDatapackManager implements DatapackManager {

    private final PackRepository repository;

    public PaperDatapackManager(PackRepository repository) {
        this.repository = repository;
    }

    @Override
    public void refreshPacks() {
        this.repository.reload();
    }

    @Override
    public Datapack getPack(String name) {
        Pack pack = this.repository.getPack(name);
        if (pack == null) {
            return null;
        }
        return new PaperDatapack(pack, this.repository.getSelectedPacks().contains(pack));
    }

    @Override
    public Collection<Datapack> getPacks() {
        return transform(this.repository.getAvailablePacks());
    }

    @Override
    public Collection<Datapack> getEnabledPacks() {
        Collection<Pack> selected = this.repository.getSelectedPacks();
        List<Datapack> packs = new ArrayList<>();
        for (Pack pack : selected) {
            packs.add(new PaperDatapack(pack, true));
        }
        return List.copyOf(packs);
    }

    private Collection<Datapack> transform(Collection<Pack> packs) {
        Collection<Pack> selected = this.repository.getSelectedPacks();
        List<Datapack> converted = new ArrayList<>();
        for (Pack pack : packs) {
            converted.add(new PaperDatapack(pack, selected.contains(pack)));
        }
        return List.copyOf(converted);
    }
}
