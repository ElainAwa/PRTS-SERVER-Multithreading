/* SPDX-License-Identifier: GPL-3.0-or-later */
/**
 * Paper helpers used by the chat, chunk, profile and plugin-jar paths.
 * Async chunk results complete on the server thread. A created profile may omit the id or the name.
 * Per-viewer rendering, an Adventure face on command senders, signed chat and paper plugin bootstrap
 * are not provided. Chunk lookups other than the two-argument and three-argument forms are not provided.
 */
package io.izzel.arclight.common.paper;
