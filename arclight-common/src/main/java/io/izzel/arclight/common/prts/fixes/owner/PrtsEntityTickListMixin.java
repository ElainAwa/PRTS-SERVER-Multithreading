/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Consumer;

/** Synchronises EntityTickList mutations and iterates a lock-free snapshot so concurrent worker discards cannot corrupt fastutil maps. */
@Mixin(EntityTickList.class)
public abstract class PrtsEntityTickListMixin implements ServerThreadOwnerPhase.EntityTickListSnapshot {

    @Shadow
    private Int2ObjectMap<Entity> active;

    @Shadow
    private Int2ObjectMap<Entity> iterated;

    @org.spongepowered.asm.mixin.Unique
    private Entity[] prts$cachedSnapshot;

    @Override
    public synchronized Entity[] prts$snapshotArray() {
        Entity[] snapshot = this.prts$cachedSnapshot;
        if (snapshot == null) {
            snapshot = this.active.values().toArray(new Entity[0]);
            this.prts$cachedSnapshot = snapshot;
        }
        return snapshot;
    }

    /** @author PRTS @reason Synchronise concurrent worker additions to the entity tick list. */
    @Overwrite
    public synchronized void add(Entity entity) {
        this.active.put(entity.getId(), entity);
        this.prts$cachedSnapshot = null;
    }

    /** @author PRTS @reason Synchronise concurrent worker removals from the entity tick list. */
    @Overwrite
    public synchronized void remove(Entity entity) {
        if (this.active.remove(entity.getId()) != null) {
            this.prts$cachedSnapshot = null;
        }
    }

    /** @author PRTS @reason Synchronise membership checks against concurrent list updates. */
    @Overwrite
    public synchronized boolean contains(Entity entity) {
        return this.active.containsKey(entity.getId());
    }

    /** @author PRTS @reason Snapshot active values under lock so callbacks and workers never corrupt iteration. */
    @Overwrite
    public void forEach(Consumer<Entity> action) {
        Entity[] snapshot;
        synchronized (this) {
            if (this.iterated != null) {
                throw new UnsupportedOperationException("Only one concurrent iteration supported");
            }
            this.iterated = this.active;
            snapshot = this.prts$cachedSnapshot;
            if (snapshot == null) {
                snapshot = this.active.values().toArray(new Entity[0]);
                this.prts$cachedSnapshot = snapshot;
            }
        }
        try {
            for (Entity entity : snapshot) {
                action.accept(entity);
            }
        } finally {
            synchronized (this) {
                this.iterated = null;
            }
        }
    }
}
