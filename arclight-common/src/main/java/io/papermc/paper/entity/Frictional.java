/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Frictional {

    public net.kyori.adventure.util.TriState getFrictionState();

    public void setFrictionState(net.kyori.adventure.util.TriState arg0);
}
