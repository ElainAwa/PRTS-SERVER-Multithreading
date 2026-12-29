/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Protects NeoForge's {@code Level.capturedBlockSnapshots} list from concurrent modification and
 * prevents unrelated parallel worker {@code setBlock} calls from capturing into a host-thread
 * placement snapshot window.
 */
@Mixin(Level.class)
public abstract class PrtsLevelCapturedSnapshotsMixin {

    @Shadow(remap = false)
    public ArrayList<BlockSnapshot> capturedBlockSnapshots;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$installSynchronizedSnapshotList(CallbackInfo ci) {
        ArrayList<BlockSnapshot> existing = this.capturedBlockSnapshots;
        SynchronizedSnapshotList safe = new SynchronizedSnapshotList();
        if (existing != null && !existing.isEmpty()) {
            safe.addAll(existing);
        }
        this.capturedBlockSnapshots = safe;
    }

    @Redirect(
        method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/Level;captureBlockSnapshots:Z",
            opcode = Opcodes.GETFIELD,
            remap = false))
    private boolean prts$ignoreHostCaptureOnWorker(Level self) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            return false;
        }
        return self.captureBlockSnapshots;
    }

    @Unique
    private static final class SynchronizedSnapshotList extends ArrayList<BlockSnapshot> {
        @Override public synchronized int size() { return super.size(); }
        @Override public synchronized boolean isEmpty() { return super.isEmpty(); }
        @Override public synchronized boolean contains(Object o) { return super.contains(o); }
        @Override public synchronized int indexOf(Object o) { return super.indexOf(o); }
        @Override public synchronized int lastIndexOf(Object o) { return super.lastIndexOf(o); }
        @Override public synchronized Object clone() { return new ArrayList<>(this); }
        @Override public synchronized Object[] toArray() { return super.toArray(); }
        @Override public synchronized <T> T[] toArray(T[] a) { return super.toArray(a); }
        @Override public synchronized BlockSnapshot get(int index) { return super.get(index); }
        @Override public synchronized BlockSnapshot set(int index, BlockSnapshot element) { return super.set(index, element); }
        @Override public synchronized boolean add(BlockSnapshot e) { return super.add(e); }
        @Override public synchronized void add(int index, BlockSnapshot element) { super.add(index, element); }
        @Override public synchronized BlockSnapshot remove(int index) { return super.remove(index); }
        @Override public synchronized boolean remove(Object o) { return super.remove(o); }
        @Override public synchronized void clear() { super.clear(); }
        @Override public synchronized boolean addAll(Collection<? extends BlockSnapshot> c) { return super.addAll(c); }
        @Override public synchronized boolean addAll(int index, Collection<? extends BlockSnapshot> c) { return super.addAll(index, c); }
        @Override public synchronized boolean removeAll(Collection<?> c) { return super.removeAll(c); }
        @Override public synchronized boolean retainAll(Collection<?> c) { return super.retainAll(c); }
        @Override public synchronized boolean removeIf(Predicate<? super BlockSnapshot> filter) { return super.removeIf(filter); }
        @Override public synchronized void forEach(Consumer<? super BlockSnapshot> action) { super.forEach(action); }
        @Override public synchronized Iterator<BlockSnapshot> iterator() { return new ArrayList<>(this).iterator(); }
        @Override public synchronized ListIterator<BlockSnapshot> listIterator() { return new ArrayList<>(this).listIterator(); }
        @Override public synchronized ListIterator<BlockSnapshot> listIterator(int index) { return new ArrayList<>(this).listIterator(index); }
        @Override public synchronized List<BlockSnapshot> subList(int fromIndex, int toIndex) { return new ArrayList<>(super.subList(fromIndex, toIndex)); }
    }
}
