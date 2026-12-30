/* SPDX-License-Identifier: GPL-3.0-or-later */
/**
 * Server-side safety, concurrency, and compatibility mixins for the Create: Aeronautics
 * ecosystem (Sable, Simulated, Aeronautics, and Offroad). Each mixin is gated on its target
 * mod via {@code @LoadIfMod} so servers without these mods incur zero bytecode transformation.
 */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;
