/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Namespaced {

    public java.lang.String getNamespace();

    public java.lang.String getKey();
}
