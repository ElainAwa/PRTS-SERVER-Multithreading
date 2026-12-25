/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Arrays;
import java.util.function.Consumer;

/** Synchronises EntityTickList mutations and backs snapshots with a dense contiguous array so
 * concurrent worker discards cannot corrupt fastutil maps and snapshots copy via Arrays.copyOf. */
@Mixin(EntityTickList.class)
public abstract class PrtsEntityTickListMixin implements ServerThreadOwnerPhase.EntityTickListSnapshot {

    @Shadow
    private Int2ObjectMap<Entity> active;

    @Shadow
    private Int2ObjectMap<Entity> iterated;

    @Unique
    private Entity[] prts$dense = new Entity[64];

    @Unique
    private int prts$denseSize;

    @Unique
    private final Int2IntOpenHashMap prts$denseIndex = new Int2IntOpenHashMap(64);

    @Unique
    private boolean prts$denseIndexReady;

    @Unique
    private Entity[] prts$cachedSnapshot;

    @Unique
    private long prts$mutationEpoch;

    @Unique
    private void prts$ensureDenseReady() {
        if (!this.prts$denseIndexReady) {
            this.prts$denseIndex.defaultReturnValue(-1);
            this.prts$denseIndexReady = true;
            if (!this.active.isEmpty()) {
                for (Entity e : this.active.values()) {
                    this.prts$denseAdd(e);
                }
            }
        }
    }

    @Unique
    private void prts$denseAdd(Entity entity) {
        int id = entity.getId();
        int existing = this.prts$denseIndex.get(id);
        if (existing >= 0) {
            this.prts$dense[existing] = entity;
            return;
        }
        int idx = this.prts$denseSize;
        if (idx == this.prts$dense.length) {
            this.prts$dense = Arrays.copyOf(this.prts$dense, idx << 1);
        }
        this.prts$dense[idx] = entity;
        this.prts$denseIndex.put(id, idx);
        this.prts$denseSize = idx + 1;
    }

    @Unique
    private void prts$denseRemove(int id) {
        int idx = this.prts$denseIndex.remove(id);
        if (idx < 0) {
            return;
        }
        int last = this.prts$denseSize - 1;
        if (idx != last) {
            Entity moved = this.prts$dense[last];
            this.prts$dense[idx] = moved;
            this.prts$denseIndex.put(moved.getId(), idx);
        }
        this.prts$dense[last] = null;
        this.prts$denseSize = last;
    }

    @Override
    public synchronized Entity[] prts$snapshotArray() {
        Entity[] snapshot = this.prts$cachedSnapshot;
        if (snapshot == null) {
            this.prts$ensureDenseReady();
            snapshot = this.prts$denseSize == 0
                ? new Entity[0]
                : Arrays.copyOf(this.prts$dense, this.prts$denseSize);
            this.prts$cachedSnapshot = snapshot;
        }
        return snapshot;
    }

    @Override
    public synchronized long prts$mutationEpoch() {
        return this.prts$mutationEpoch;
    }

    /** @author PRTS @reason Synchronise concurrent worker additions to the entity tick list. */
    @Overwrite
    public synchronized void add(Entity entity) {
        this.prts$ensureDenseReady();
        this.active.put(entity.getId(), entity);
        this.prts$denseAdd(entity);
        this.prts$cachedSnapshot = null;
        this.prts$mutationEpoch++;
    }

    /** @author PRTS @reason Synchronise concurrent worker removals from the entity tick list. */
    @Overwrite
    public synchronized void remove(Entity entity) {
        this.prts$ensureDenseReady();
        int id = entity.getId();
        if (this.active.remove(id) != null) {
            this.prts$denseRemove(id);
            this.prts$cachedSnapshot = null;
            this.prts$mutationEpoch++;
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
                this.prts$ensureDenseReady();
                snapshot = this.prts$denseSize == 0
                    ? new Entity[0]
                    : Arrays.copyOf(this.prts$dense, this.prts$denseSize);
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
