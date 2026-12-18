/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.chat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

public final class PaperJoinMessages {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private PaperJoinMessages() {
    }

    public static String write(Component message) {
        if (message == null) {
            return "";
        }
        return LEGACY.serialize(message);
    }

    public static Component read(String message) {
        if (message == null || message.isEmpty()) {
            return null;
        }
        return LEGACY.deserialize(message);
    }

    public static List<Component> readLines(List<String> lines) {
        if (lines == null) {
            return null;
        }
        List<Component> read = new ArrayList<>(lines.size());
        for (String line : lines) {
            read.add(read(line));
        }
        return read;
    }

    public static List<String> writeLineList(List<? extends Component> lines) {
        if (lines == null) {
            return null;
        }
        List<String> written = new ArrayList<>(lines.size());
        for (Component line : lines) {
            written.add(write(line));
        }
        return written;
    }
}
