/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.DebugPackets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.EuclideanGameEventListenerRegistry;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.GameEventListenerRegistry;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Arrays;
import java.util.Optional;

/** Makes EuclideanGameEventListenerRegistry concurrent with zero-lock copy-on-write snapshot
 * iteration while tracking per-level registrations for O(1) empty-world fast skips. */
@Mixin(EuclideanGameEventListenerRegistry.class)
public abstract class PrtsGameEventListenerTrackerMixin {

    @Unique
    private static final GameEventListener[] PRTS$EMPTY = new GameEventListener[0];

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private int sectionY;

    @Shadow
    @Final
    private EuclideanGameEventListenerRegistry.OnEmptyAction onEmptyAction;

    @Shadow
    private static Optional<Vec3> getPostableListenerPosition(ServerLevel level, Vec3 pos,
                                                              GameEventListener listener) {
        throw new AssertionError();
    }

    @Unique
    private final Object prts$lock = new Object();

    @Unique
    private volatile GameEventListener[] prts$snapshot = PRTS$EMPTY;

    /** @author PRTS @reason Lock-free empty check from COW snapshot array. */
    @Overwrite
    public boolean isEmpty() {
        return this.prts$snapshot.length == 0;
    }

    /** @author PRTS @reason Synchronized COW array append for concurrent entity listener moves. */
    @Overwrite
    public void register(GameEventListener listener) {
        GameEventFastTrack.noteRegistered(this.level, listener);
        synchronized (this.prts$lock) {
            GameEventListener[] cur = this.prts$snapshot;
            GameEventListener[] next = Arrays.copyOf(cur, cur.length + 1);
            next[cur.length] = listener;
            this.prts$snapshot = next;
        }
        DebugPackets.sendGameEventListenerInfo(this.level, listener);
    }

    /** @author PRTS @reason Synchronized COW array removal with lock-free empty callback dispatch. */
    @Overwrite
    public void unregister(GameEventListener listener) {
        GameEventFastTrack.noteUnregistered(this.level, listener);
        boolean becameEmpty = false;
        synchronized (this.prts$lock) {
            GameEventListener[] cur = this.prts$snapshot;
            int idx = -1;
            for (int i = 0; i < cur.length; i++) {
                if (cur[i] == listener || (listener != null && listener.equals(cur[i]))) {
                    idx = i;
                    break;
                }
            }
            if (idx >= 0) {
                if (cur.length == 1) {
                    this.prts$snapshot = PRTS$EMPTY;
                    becameEmpty = true;
                } else {
                    GameEventListener[] next = new GameEventListener[cur.length - 1];
                    System.arraycopy(cur, 0, next, 0, idx);
                    System.arraycopy(cur, idx + 1, next, idx, cur.length - idx - 1);
                    this.prts$snapshot = next;
                }
            } else {
                becameEmpty = cur.length == 0;
            }
        }
        if (becameEmpty) {
            this.onEmptyAction.apply(this.sectionY);
        }
    }

    /** @author PRTS @reason Lock-free zero-allocation COW snapshot iteration for game event dispatch. */
    @Overwrite
    public boolean visitInRangeListeners(Holder<GameEvent> event, Vec3 pos,
                                         GameEvent.Context context,
                                         GameEventListenerRegistry.ListenerVisitor visitor) {
        GameEventListener[] snap = this.prts$snapshot;
        if (snap.length == 0) {
            return false;
        }
        boolean visited = false;
        for (int i = 0; i < snap.length; i++) {
            GameEventListener listener = snap[i];
            Optional<Vec3> listenerPos = getPostableListenerPosition(this.level, pos, listener);
            if (listenerPos.isPresent()) {
                visitor.visit(listener, listenerPos.get());
                visited = true;
            }
        }
        return visited;
    }
}
