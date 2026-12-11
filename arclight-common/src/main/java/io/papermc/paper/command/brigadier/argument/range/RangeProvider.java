/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument.range;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RangeProvider<T extends java.lang.Comparable<?>> {

    public com.google.common.collect.Range<T> range();
}
