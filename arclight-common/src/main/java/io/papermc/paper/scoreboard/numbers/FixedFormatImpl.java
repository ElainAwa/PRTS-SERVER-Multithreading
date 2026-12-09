/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.scoreboard.numbers;

import net.kyori.adventure.text.Component;

record FixedFormatImpl(Component component) implements FixedFormat {

    @Override
    public Component asComponent() {
        return component();
    }
}
