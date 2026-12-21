/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.functionalstorage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import io.izzel.arclight.common.prts.support.PrtsModSupportStats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/**
 * Guards {@code ConnectedDrawers.rebuild()} against re-entrant invocations triggered when a
 * controller's connected drawers span a chunk boundary and {@code level.getBlockEntity} inside
 * {@code ArrayList.removeIf} synchronously promotes an adjacent chunk whose drawer calls back into
 * the same controller. Re-entrant calls mark a pending pass and return immediately so the outer
 * iteration finishes without throwing {@link java.util.ConcurrentModificationException}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "functionalstorage", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.buuz135.functionalstorage.util.ConnectedDrawers", remap = false)
public abstract class PrtsFunctionalStorageConnectedDrawersMixin {

    @Unique
    private static final int PRTS_MAX_REBUILD_PASSES = 4;

    @Unique
    private transient boolean prts$rebuilding;

    @Unique
    private transient boolean prts$rebuildPending;

    @WrapMethod(method = "rebuild", remap = false)
    private void prts$guardReentrantRebuild(Operation<Void> original) {
        if (!PrtsConfigManager.feature(PrtsConfigManager.MODSUPPORT, "guard-functionalstorage-drawer-rebuild", true)) {
            original.call();
            return;
        }
        synchronized (this) {
            if (this.prts$rebuilding) {
                this.prts$rebuildPending = true;
                PrtsModSupportStats.count("functionalstorage-reentrant-rebuilds-deferred");
                return;
            }
            this.prts$rebuilding = true;
            this.prts$rebuildPending = false;
        }
        int passes = 0;
        try {
            while (true) {
                original.call();
                synchronized (this) {
                    if (!this.prts$rebuildPending || ++passes >= PRTS_MAX_REBUILD_PASSES) {
                        this.prts$rebuilding = false;
                        this.prts$rebuildPending = false;
                        return;
                    }
                    this.prts$rebuildPending = false;
                }
            }
        } catch (Throwable failure) {
            synchronized (this) {
                this.prts$rebuilding = false;
                this.prts$rebuildPending = false;
            }
            throw failure;
        }
    }
}
