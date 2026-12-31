/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import net.minecraft.nbt.CompoundTag;

/** Per-entity fast cache for checking the SophisticatedBackpacks persistent data marker. */
public interface PrtsBackpackTagCacheBridge {

    boolean prts$hasSophisticatedBackpackTag(CompoundTag rawPersistentData);
}
