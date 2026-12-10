/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface SkinParts {

    public boolean hasCapeEnabled();

    public boolean hasJacketEnabled();

    public boolean hasLeftSleeveEnabled();

    public boolean hasRightSleeveEnabled();

    public boolean hasLeftPantsEnabled();

    public boolean hasRightPantsEnabled();

    public boolean hasHatsEnabled();

    public int getRaw();
}
