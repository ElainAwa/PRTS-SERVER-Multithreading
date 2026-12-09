/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.scoreboard.numbers;

import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.StyleBuilderApplicable;

/**
 * A format for the number shown beside a score.
 */
public interface NumberFormat {

    static NumberFormat blank() {
        return BlankFormatImpl.INSTANCE;
    }

    static StyledFormat noStyle() {
        return StyledFormatImpl.NO_STYLE;
    }

    static StyledFormat styled(Style style) {
        return new StyledFormatImpl(style);
    }

    static StyledFormat styled(StyleBuilderApplicable... style) {
        return styled(Style.style(style));
    }

    static FixedFormat fixed(ComponentLike component) {
        return new FixedFormatImpl(component.asComponent());
    }
}
