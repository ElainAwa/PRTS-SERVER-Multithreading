/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The point-of-interest record's real acquire/release body and its own lifecycle identity.
 * Behaviour: with the bridge on, the original body runs exactly once inside the canonical
 * short-lived occupancy credential of the record the manager's own call site bound; the credential
 * is released only after a normal return and retained (isolated) when the callback throws, so an
 * unknown effect is never reported as a clean release. The record owns one occurrence field, so a
 * later raw host call reuses the actual world/incarnation the manager bound and a retired object is
 * refused. Why here: freeTickets and its dirty callback live only on the record, and one field per
 * record avoids a global map. Invariant: off runs the original untouched; no capacity algorithm is
 * copied and no lock is added; a failing body keeps its effect and rethrows. */
package io.izzel.arclight.common.prts.fixes.waitpoints;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiRecordIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiRecordOccurrence;
import io.izzel.arclight.common.prts.kernel.domain.entity.interaction.PoiSingleWinnerWiring;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(PoiRecord.class)
public abstract class PrtsPoiRecordCapacityMixin implements PoiRecordIdentity {

    @Unique
    private volatile PoiRecordOccurrence prts$occurrence;

    @Override
    public PoiRecordOccurrence bridge$occurrence() {
        PoiRecordOccurrence occurrence = prts$occurrence;
        if (occurrence != null) {
            return occurrence;
        }
        synchronized (this) {
            if (prts$occurrence == null) {
                prts$occurrence = new PoiRecordOccurrence();
            }
            return prts$occurrence;
        }
    }

    @WrapMethod(method = "acquireTicket")
    private boolean prts$acquireTicket(Operation<Boolean> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            synchronized (this) {
                return original.call();
            }
        }
        return PoiSingleWinnerWiring.acquireRecord(PoiSingleWinnerWiring.productionAuthority(),
            (PoiRecord) (Object) this, original::call);
    }

    @WrapMethod(method = "releaseTicket")
    private boolean prts$releaseTicket(Operation<Boolean> original) {
        if (!PoiSingleWinnerWiring.enabled()) {
            synchronized (this) {
                return original.call();
            }
        }
        return PoiSingleWinnerWiring.releaseRecord(PoiSingleWinnerWiring.productionAuthority(),
            (PoiRecord) (Object) this, original::call);
    }
}
