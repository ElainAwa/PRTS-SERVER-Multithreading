/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.EuclideanGameEventListenerRegistry;
import net.minecraft.world.level.gameevent.GameEventListenerRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.ConcurrentHashMap;

/** Replaces LevelChunk's unsynchronized Int2ObjectOpenHashMap for game event listener sections with
 * a ConcurrentHashMap so entities carrying DynamicGameEventListeners move safely across workers. */
@Mixin(LevelChunk.class)
public abstract class PrtsLevelChunkGameEventConcurrencyMixin {

    @Shadow
    @Final
    Level level;

    @Unique
    private final ConcurrentHashMap<Integer, GameEventListenerRegistry> prts$gameEventSections =
        new ConcurrentHashMap<>(4);

    /** @author PRTS @reason Serve section game-event listener registries from a concurrent map. */
    @Overwrite
    public GameEventListenerRegistry getListenerRegistry(int sectionY) {
        if (this.level instanceof ServerLevel serverLevel) {
            return this.prts$gameEventSections.computeIfAbsent(sectionY,
                y -> new EuclideanGameEventListenerRegistry(serverLevel, y, this::removeGameEventListenerRegistry));
        }
        return GameEventListenerRegistry.NOOP;
    }

    /** @author PRTS @reason Remove empty section game-event listener registry atomically. */
    @Overwrite
    private void removeGameEventListenerRegistry(int sectionY) {
        this.prts$gameEventSections.remove(sectionY);
    }
}
