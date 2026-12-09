/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.scoreboard.numbers;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * A score number format that replaces the number with one component.
 */
public interface FixedFormat extends NumberFormat, ComponentLike {

    Component component();
}
