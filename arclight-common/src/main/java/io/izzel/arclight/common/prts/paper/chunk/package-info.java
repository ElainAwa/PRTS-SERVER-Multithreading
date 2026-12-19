/* SPDX-License-Identifier: GPL-3.0-or-later */
/**
 * Async chunk loads start without waiting on the main thread, and the Bukkit result completes there.
 * An urgent request marks the chunk so the parallel generator can promote it.
 */
package io.izzel.arclight.common.prts.paper.chunk;
