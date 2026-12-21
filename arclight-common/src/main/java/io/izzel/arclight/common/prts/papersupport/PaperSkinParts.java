/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.SkinParts;

public final class PaperSkinParts implements SkinParts {

    private final int raw;

    public PaperSkinParts(int raw) {
        this.raw = raw;
    }

    @Override
    public boolean hasCapeEnabled() {
        return (this.raw & 1) == 1;
    }

    @Override
    public boolean hasJacketEnabled() {
        return (this.raw >> 1 & 1) == 1;
    }

    @Override
    public boolean hasLeftSleeveEnabled() {
        return (this.raw >> 2 & 1) == 1;
    }

    @Override
    public boolean hasRightSleeveEnabled() {
        return (this.raw >> 3 & 1) == 1;
    }

    @Override
    public boolean hasLeftPantsEnabled() {
        return (this.raw >> 4 & 1) == 1;
    }

    @Override
    public boolean hasRightPantsEnabled() {
        return (this.raw >> 5 & 1) == 1;
    }

    @Override
    public boolean hasHatsEnabled() {
        return (this.raw >> 6 & 1) == 1;
    }

    @Override
    public int getRaw() {
        return this.raw;
    }
}
