/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

/**
 * The lifecycle identity a real point-of-interest record owns. It is implemented by the record
 * itself (the mixin adds one occurrence field per record), not by a global map, so a record that
 * was accessed through a manager keeps the actual world, incarnation and lifetime generation it was
 * bound to when a later raw host call reaches the same object.
 */
public interface PoiRecordIdentity {

    /** The occurrence owned by this record; one instance per record, never null. */
    PoiRecordOccurrence bridge$occurrence();
}
