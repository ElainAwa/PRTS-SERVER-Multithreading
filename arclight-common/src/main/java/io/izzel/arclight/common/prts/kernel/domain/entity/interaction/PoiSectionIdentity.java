/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

/**
 * The lifecycle identity a real point-of-interest section owns. The production mixin adds one
 * binding per section; the binding is filled from the actual manager that created or loaded the
 * section, never from the actor that happens to write it, so directory changes can be governed by
 * the section's own world and incarnation.
 */
public interface PoiSectionIdentity {

    /** The binding owned by this section; one instance per section, never null. */
    PoiSectionBinding bridge$sectionBinding();
}
