/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.scoreboard.numbers;

import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.StyleBuilderApplicable;

/**
 * A score number format that applies one style.
 */
public interface StyledFormat extends NumberFormat, StyleBuilderApplicable {

    Style style();
}
