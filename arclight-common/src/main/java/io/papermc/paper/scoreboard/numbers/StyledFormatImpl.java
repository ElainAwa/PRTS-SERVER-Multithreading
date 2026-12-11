/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.scoreboard.numbers;

import net.kyori.adventure.text.format.Style;

record StyledFormatImpl(Style style) implements StyledFormat {

    static final StyledFormat NO_STYLE = new StyledFormatImpl(Style.empty());

    @Override
    public void styleApply(Style.Builder builder) {
        builder.merge(this.style);
    }
}
