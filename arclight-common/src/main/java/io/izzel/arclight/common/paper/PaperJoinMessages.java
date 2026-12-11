/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts a section-signed string and a component. Empty or null reads as null; a null component writes as empty.
 * A null line list writes as null.
 */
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

    public static String[] writeLines(List<Component> lines) {
        if (lines == null) {
            return null;
        }
        String[] written = new String[lines.size()];
        for (int index = 0; index < lines.size(); index++) {
            written[index] = write(lines.get(index));
        }
        return written;
    }

    /** Returns each stored line as a component. A null list reads as null. */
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

    /** Returns each component as a stored line. A null list writes as null. */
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
