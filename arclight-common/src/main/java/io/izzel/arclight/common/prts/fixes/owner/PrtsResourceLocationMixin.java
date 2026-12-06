/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Caches immutable ResourceLocation.toString() and hashCode() to eliminate per-tick String
 * allocations across dimension and registry key lookups on worker and server threads. */
@Mixin(ResourceLocation.class)
public abstract class PrtsResourceLocationMixin {

    @Shadow
    @Final
    private String namespace;

    @Shadow
    @Final
    private String path;

    @Unique
    private String prts$cachedString;

    @Unique
    private int prts$cachedHash;

    @Unique
    private boolean prts$hashIsZero;

    /** @author PRTS @reason Memoize immutable namespace:path string on ResourceLocation. */
    @Overwrite
    public String toString() {
        String s = this.prts$cachedString;
        if (s == null) {
            s = this.namespace + ":" + this.path;
            this.prts$cachedString = s;
        }
        return s;
    }

    /** @author PRTS @reason Memoize immutable ResourceLocation hashCode. */
    @Overwrite
    public int hashCode() {
        int h = this.prts$cachedHash;
        if (h == 0 && !this.prts$hashIsZero) {
            h = 31 * this.namespace.hashCode() + this.path.hashCode();
            if (h == 0) {
                this.prts$hashIsZero = true;
            } else {
                this.prts$cachedHash = h;
            }
        }
        return h;
    }
}
