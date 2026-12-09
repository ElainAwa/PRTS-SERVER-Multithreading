/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The section is the real point-of-interest directory and owns its actual world identity.
 * Behaviour: the private add and clear (which update both the record map and the by-type index and
 * run no dirty callback) are wrapped whole under a short write lock plus the canonical position
 * right; remove opens the right at the record-map removal and closes it right after the by-type set
 * removal, before the log and dirty callback, so both indexes finish inside the held right and the
 * dirty callback runs outside in original order. Why here: only the section knows the dual index and
 * the actual record. Invariant: off returns the original immediately without touching the lock; the
 * write lock is taken with tryLock and faults before the first effect instead of waiting; a remove
 * scope is a per-call stack entry, so a reentrant remove never closes another call's scope and an
 * absent removal pushes nothing; exceptions close the call's own scopes and preserve the original
 * failure with settlement failures suppressed. */
package io.izzel.arclight.common.prts.fixes.waitpoints;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSectionBinding;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSectionIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSingleWinnerWiring;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@Mixin(PoiSection.class)
public abstract class PrtsPoiSectionSingleWinnerMixin implements PoiSectionIdentity {

    @Shadow @Final private Short2ObjectMap<PoiRecord> records;

    @Unique
    private volatile PoiSectionBinding prts$sectionBinding;
    @Unique
    private volatile ReentrantReadWriteLock prts$directoryLock;
    /** One scope per remove call on this thread; a reentrant remove pushes its own entry. */
    @Unique
    private static final ThreadLocal<Deque<Object[]>> PRTS_REMOVE_SCOPES =
        ThreadLocal.withInitial(ArrayDeque::new);

    @Override
    public PoiSectionBinding bridge$sectionBinding() {
        PoiSectionBinding binding = prts$sectionBinding;
        if (binding != null) {
            return binding;
        }
        synchronized (this) {
            if (prts$sectionBinding == null) {
                prts$sectionBinding = new PoiSectionBinding();
            }
            return prts$sectionBinding;
        }
    }

    @Unique
    private ReentrantReadWriteLock prts$directoryLock() {
        ReentrantReadWriteLock lock = prts$directoryLock;
        if (lock != null) {
            return lock;
        }
        synchronized (this) {
            if (prts$directoryLock == null) {
                prts$directoryLock = new ReentrantReadWriteLock();
            }
            return prts$directoryLock;
        }
    }

    @WrapOperation(method = "release",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/village/poi/PoiRecord;releaseTicket()Z"))
    private static boolean prts$bindReleaseCandidate(PoiRecord record, Operation<Boolean> original) {
        PoiSingleWinnerWiring.Binding binding = PoiSingleWinnerWiring.bindReleaseCandidate(record);
        try {
            return original.call(record);
        } finally {
            PoiSingleWinnerWiring.restoreCandidate(binding);
        }
    }

    /** The private add updates the record map and the by-type index and runs no dirty callback, so
     * the whole native method runs inside the short write lock and the position right. */
    @WrapMethod(method = "add(Lnet/minecraft/world/entity/ai/village/poi/PoiRecord;)Z")
    private boolean prts$addDirectory(PoiRecord record, Operation<Boolean> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            return original.call(record);
        }
        short key = SectionPos.sectionRelativePos(record.getPos());
        ReentrantReadWriteLock lock = prts$directoryLock();
        if (!lock.writeLock().tryLock()) {
            throw new IllegalStateException(
                "the point-of-interest section directory is being changed by another writer");
        }
        try {
            return PoiSingleWinnerWiring.directoryMutation(bridge$sectionBinding(),
                record.getPos().asLong(), () -> {
                    PoiRecord before = records.get(key);
                    boolean added = original.call(record);
                    if (added && before != null && before != record && records.get(key) == record) {
                        PoiSingleWinnerWiring.retireRecord(before);
                    }
                    return added;
                });
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** The private clear updates the record map and the by-type index and runs no dirty callback. */
    @WrapMethod(method = "clear")
    private void prts$clearDirectory(Operation<Void> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            original.call();
            return;
        }
        ReentrantReadWriteLock lock = prts$directoryLock();
        if (!lock.writeLock().tryLock()) {
            throw new IllegalStateException(
                "the point-of-interest section directory is being changed by another writer");
        }
        try {
            List<PoiRecord> before = new ArrayList<>(records.values());
            PoiSingleWinnerWiring.directoryClear(bridge$sectionBinding(), before, original::call);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Opens the position right at the record-map removal; the record map read happens under the
     * write lock, then the non-blocking position admission, then the original record-map removal. */
    @WrapOperation(method = "remove(Lnet/minecraft/core/BlockPos;)V",
        at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/shorts/Short2ObjectMap;remove(S)Ljava/lang/Object;",
            ordinal = 0))
    private Object prts$removePrefix(Short2ObjectMap<?> map, short key, Operation<Object> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            return original.call(map, key);
        }
        ReentrantReadWriteLock lock = prts$directoryLock();
        if (!lock.writeLock().tryLock()) {
            throw new IllegalStateException(
                "the point-of-interest section directory is being changed by another writer");
        }
        boolean scopeOwnsLock = false;
        PoiRecord record = null;
        PoiSingleWinnerWiring.DirectoryHold hold = null;
        try {
            Object before = map.get(key);
            if (before == null) {
                return original.call(map, key);
            }
            record = (PoiRecord) before;
            hold = PoiSingleWinnerWiring.beginDirectory(bridge$sectionBinding(),
                record.getPos().asLong());
            Object removed = original.call(map, key);
            PRTS_REMOVE_SCOPES.get().push(new Object[] {this, hold, record, key, lock});
            scopeOwnsLock = true;
            hold = null;
            return removed;
        } catch (RuntimeException | Error failure) {
            // A partial record-map removal is a real effect, not no-effect: retire the record the
            // primary map already dropped and retain the position right as unknown. Never let the
            // settlement mask the original failure.
            if (hold != null) {
                if (record != null && records.get(key) != record) {
                    try {
                        PoiSingleWinnerWiring.retireRecord(record);
                    } catch (RuntimeException | Error retireFailure) {
                        failure.addSuppressed(retireFailure);
                    }
                }
                try {
                    PoiSingleWinnerWiring.endDirectory(hold, failure);
                } catch (RuntimeException | Error settlementFailure) {
                    failure.addSuppressed(settlementFailure);
                }
            }
            throw failure;
        } finally {
            if (!scopeOwnsLock) {
                lock.writeLock().unlock();
            }
        }
    }

    /** Closes the right right after the by-type set removal returns, before the log and dirty. */
    @WrapOperation(method = "remove(Lnet/minecraft/core/BlockPos;)V",
        at = @At(value = "INVOKE", target = "Ljava/util/Set;remove(Ljava/lang/Object;)Z",
            ordinal = 0))
    private boolean prts$removeTail(@SuppressWarnings("rawtypes") Set set, Object value,
                                    Operation<Boolean> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            return original.call(set, value);
        }
        boolean removed;
        try {
            removed = original.call(set, value);
        } catch (RuntimeException | Error failure) {
            prts$closeRemoveScope(failure);
            throw failure;
        }
        prts$closeRemoveScope(null);
        return removed;
    }

    /** Cleanup only: closes this call's own scopes on a normal or exceptional exit and never holds
     * the lock itself. Scopes pushed by an enclosing call are below the baseline and untouched. */
    @WrapMethod(method = "remove(Lnet/minecraft/core/BlockPos;)V")
    private void prts$removeCleanup(net.minecraft.core.BlockPos pos, Operation<Void> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            original.call(pos);
            return;
        }
        Deque<Object[]> scopes = PRTS_REMOVE_SCOPES.get();
        int baseline = scopes.size();
        try {
            original.call(pos);
        } catch (RuntimeException | Error failure) {
            prts$closeScopesAbove(scopes, baseline, failure);
            throw failure;
        }
        prts$closeScopesAbove(scopes, baseline, null);
    }

    @Unique
    private void prts$closeRemoveScope(Throwable thrown) {
        Deque<Object[]> scopes = PRTS_REMOVE_SCOPES.get();
        Object[] scope = scopes.poll();
        if (scope == null) {
            return;
        }
        if (scope[0] != this) {
            scopes.push(scope);
            return;
        }
        prts$settleScope(scope, thrown);
        if (scopes.isEmpty()) {
            PRTS_REMOVE_SCOPES.remove();
        }
    }

    @Unique
    private void prts$closeScopesAbove(Deque<Object[]> scopes, int baseline, Throwable thrown) {
        Throwable first = null;
        while (scopes.size() > baseline) {
            Object[] scope = scopes.pop();
            try {
                prts$settleScope(scope, thrown);
            } catch (RuntimeException | Error failure) {
                if (thrown != null) {
                    thrown.addSuppressed(failure);
                } else if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (scopes.isEmpty()) {
            PRTS_REMOVE_SCOPES.remove();
        }
        if (first != null) {
            prts$throw(first);
        }
    }

    @Unique
    private void prts$settleScope(Object[] scope, Throwable thrown) {
        PoiSingleWinnerWiring.DirectoryHold hold = (PoiSingleWinnerWiring.DirectoryHold) scope[1];
        PoiRecord before = (PoiRecord) scope[2];
        short key = (Short) scope[3];
        ReentrantReadWriteLock lock = (ReentrantReadWriteLock) scope[4];
        Throwable closeFailure = null;
        try {
            if (before != null && records.get(key) != before) {
                try {
                    PoiSingleWinnerWiring.retireRecord(before);
                } catch (RuntimeException | Error retireFailure) {
                    closeFailure = retireFailure;
                }
            }
        } finally {
            // The right is always settled even if the retirement throw, and the lock always unlocks.
            try {
                PoiSingleWinnerWiring.endDirectory(hold,
                    thrown == null ? closeFailure : thrown);
            } catch (RuntimeException | Error settlementFailure) {
                if (closeFailure == null) {
                    closeFailure = settlementFailure;
                } else if (thrown != null) {
                    thrown.addSuppressed(settlementFailure);
                } else {
                    closeFailure.addSuppressed(settlementFailure);
                }
            } finally {
                lock.writeLock().unlock();
            }
        }
        if (closeFailure != null) {
            if (thrown != null) {
                thrown.addSuppressed(closeFailure);
            } else {
                prts$throw(closeFailure);
            }
        }
    }

    @Unique
    private static void prts$throw(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException(failure);
    }
}
