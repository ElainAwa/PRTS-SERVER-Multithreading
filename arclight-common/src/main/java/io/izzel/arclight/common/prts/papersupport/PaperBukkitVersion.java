/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Reads the Bukkit API version string that CraftBukkit normally takes from a Maven pom.
 */
public final class PaperBukkitVersion {

    static final String UNKNOWN = "Unknown-Version";

    private static final String[] RESOURCES = {
        "META-INF/maven/io.papermc.paper/paper-api/pom.properties",
        "META-INF/maven/org.spigotmc/spigot-api/pom.properties",
        "META-INF/maven/org.bukkit/bukkit/pom.properties"
    };

    private PaperBukkitVersion() {
    }

    public static String read(ClassLoader loader) {
        if (loader == null) {
            return UNKNOWN;
        }
        for (String resource : RESOURCES) {
            String version = readVersion(loader, resource);
            if (version != null) {
                return version;
            }
        }
        return UNKNOWN;
    }

    private static String readVersion(ClassLoader loader, String resource) {
        try (InputStream stream = loader.getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            Properties properties = new Properties();
            properties.load(stream);
            String version = properties.getProperty("version");
            if (version == null || version.isBlank()) {
                return null;
            }
            return version;
        } catch (IOException ignored) {
            return null;
        }
    }
}
