/* SPDX-License-Identifier: GPL-3.0-or-later */
/**
 * The point-of-interest manager's actual lifecycle identity: the real manager owns weak references
 * to the real server level and the real chunk cache that constructed it, bound once and permanently
 * closed by the real close path. It substitutes no world, stores no record-to-world claim and
 * grants no resource token.
 */
package io.izzel.arclight.common.prts.fixes.poiidentity;
