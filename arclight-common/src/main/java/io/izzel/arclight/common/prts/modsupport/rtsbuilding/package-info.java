/* SPDX-License-Identifier: GPL-3.0-or-later */
/**
 * RTS Building interoperability guards. Mixins in this package activate only when the
 * {@code rtsbuilding} mod is present and keep plugin durability checkpoints scoped to the acting
 * player without stalling the server thread on global IO worker drains.
 */
package io.izzel.arclight.common.prts.modsupport.rtsbuilding;
