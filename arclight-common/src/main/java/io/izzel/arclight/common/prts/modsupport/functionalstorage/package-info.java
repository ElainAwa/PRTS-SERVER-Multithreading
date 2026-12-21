/* SPDX-License-Identifier: GPL-3.0-or-later */
/**
 * Functional Storage interoperability guards. Mixins in this package activate only when the
 * {@code functionalstorage} mod is present and protect controller rebuild paths against re-entrant
 * chunk-load mutations.
 */
package io.izzel.arclight.common.prts.modsupport.functionalstorage;
