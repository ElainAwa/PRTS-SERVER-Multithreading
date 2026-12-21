/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import org.bukkit.plugin.InvalidDescriptionException;
import org.bukkit.plugin.PluginDescriptionFile;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Classifies and parses Bukkit {@code plugin.yml} and Paper {@code paper-plugin.yml} archives.
 */
public final class PaperPluginJars {

    public static final String BUKKIT = "BUKKIT";
    public static final String PAPER = "PAPER";
    public static final String PAPER_BOOTSTRAPPER = "PAPER_BOOTSTRAPPER";
    public static final String PAPER_PLUGIN_LOADER = "PAPER_PLUGIN_LOADER";
    public static final String NOT_A_PLUGIN = "NOT_A_PLUGIN";

    /** Optional loader and bootstrapper class names declared in a Paper-only plugin descriptor. */
    public record PaperMetadata(String loaderClass, String bootstrapperClass) {

        public boolean hasHooks() {
            return loaderClass != null || bootstrapperClass != null;
        }
    }

    private PaperPluginJars() {
    }

    public static String classify(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            if (file.getJarEntry("plugin.yml") != null) {
                return BUKKIT;
            }
            JarEntry paper = file.getJarEntry("paper-plugin.yml");
            if (paper == null) {
                return NOT_A_PLUGIN;
            }
            Map<?, ?> meta = loadYaml(file, paper);
            if (present(meta, "bootstrapper") || bootstrapDependencies(meta)) {
                return PAPER_BOOTSTRAPPER;
            }
            if (present(meta, "loader")) {
                return PAPER_PLUGIN_LOADER;
            }
            return PAPER;
        }
    }

    /**
     * Reads optional {@code loader} and {@code bootstrapper} declarations for a Paper-only plugin
     * jar. Returns {@code null} when the jar provides {@code plugin.yml} or lacks {@code paper-plugin.yml}.
     */
    public static PaperMetadata readPaperMetadata(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            if (file.getJarEntry("plugin.yml") != null) {
                return null;
            }
            JarEntry paper = file.getJarEntry("paper-plugin.yml");
            if (paper == null) {
                return null;
            }
            Map<?, ?> meta = loadYaml(file, paper);
            String loader = optionalString(meta, "loader");
            String bootstrapper = optionalString(meta, "bootstrapper");
            return new PaperMetadata(loader, bootstrapper);
        }
    }

    public static PluginDescriptionFile description(Path jar) throws IOException, InvalidDescriptionException {
        try (JarFile file = new JarFile(jar.toFile())) {
            JarEntry bukkit = file.getJarEntry("plugin.yml");
            if (bukkit != null) {
                try (InputStream stream = file.getInputStream(bukkit)) {
                    return new PluginDescriptionFile(stream);
                }
            }
            JarEntry paper = file.getJarEntry("paper-plugin.yml");
            if (paper == null) {
                throw new InvalidDescriptionException("Jar does not contain plugin.yml");
            }
            return new PluginDescriptionFile(new StringReader(bukkitYaml(loadYaml(file, paper))));
        }
    }

    private static Map<?, ?> loadYaml(JarFile file, JarEntry entry) throws IOException {
        try (InputStream stream = file.getInputStream(entry)) {
            Object loaded = new Yaml().load(stream);
            if (!(loaded instanceof Map<?, ?> map)) {
                throw new IOException("paper-plugin.yml is not a map");
            }
            return map;
        }
    }

    private static boolean present(Map<?, ?> meta, String key) {
        return optionalString(meta, key) != null;
    }

    private static String optionalString(Map<?, ?> meta, String key) {
        Object value = meta.get(key);
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static boolean bootstrapDependencies(Map<?, ?> meta) {
        Object dependencies = meta.get("dependencies");
        if (!(dependencies instanceof Map<?, ?> map)) {
            return false;
        }
        Object bootstrap = map.get("bootstrap");
        return bootstrap instanceof Map<?, ?> nested && !nested.isEmpty()
            || bootstrap instanceof Iterable<?> list && list.iterator().hasNext();
    }

    private static String bukkitYaml(Map<?, ?> meta) throws InvalidDescriptionException {
        Map<String, Object> bukkit = new LinkedHashMap<>();
        bukkit.put("name", required(meta, "name"));
        bukkit.put("main", required(meta, "main"));
        bukkit.put("version", required(meta, "version"));
        copy(meta, bukkit, "api-version");
        copy(meta, bukkit, "description");
        copy(meta, bukkit, "website");
        copy(meta, bukkit, "prefix");
        copy(meta, bukkit, "load");
        copy(meta, bukkit, "authors");
        copy(meta, bukkit, "author");
        copy(meta, bukkit, "contributors");
        copy(meta, bukkit, "libraries");
        copy(meta, bukkit, "permissions");
        copy(meta, bukkit, "default-permission");
        copy(meta, bukkit, "provides");
        copy(meta, bukkit, "folia-supported");
        List<String> depend = new ArrayList<>();
        List<String> soft = new ArrayList<>();
        List<String> before = new ArrayList<>();
        readServerDependencies(meta.get("dependencies"), depend, soft, before);
        if (!depend.isEmpty()) {
            bukkit.put("depend", depend);
        }
        if (!soft.isEmpty()) {
            bukkit.put("softdepend", soft);
        }
        if (!before.isEmpty()) {
            bukkit.put("loadbefore", before);
        }
        return new Yaml().dump(bukkit);
    }

    private static String required(Map<?, ?> meta, String key) throws InvalidDescriptionException {
        Object value = meta.get(key);
        if (value == null || value.toString().isBlank()) {
            throw new InvalidDescriptionException("paper-plugin.yml is missing " + key);
        }
        return value.toString();
    }

    private static void copy(Map<?, ?> from, Map<String, Object> to, String key) {
        Object value = from.get(key);
        if (value != null) {
            to.put(key, value);
        }
    }

    private static void readServerDependencies(Object dependencies, List<String> depend, List<String> soft,
            List<String> before) {
        Object server = dependencies;
        if (dependencies instanceof Map<?, ?> map && map.containsKey("server")) {
            server = map.get("server");
        }
        if (server instanceof Iterable<?> list && !(server instanceof Map)) {
            for (Object entry : list) {
                if (entry != null) {
                    depend.add(entry.toString());
                }
            }
            return;
        }
        if (!(server instanceof Map<?, ?> map)) {
            return;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            String name = entry.getKey().toString();
            boolean required = true;
            String loadOrder = "OMIT";
            if (entry.getValue() instanceof Map<?, ?> spec) {
                Object requiredValue = spec.get("required");
                if (requiredValue instanceof Boolean flag) {
                    required = flag;
                }
                Object load = spec.get("load");
                if (load != null && !load.toString().isBlank()) {
                    loadOrder = load.toString().trim().toUpperCase(java.util.Locale.ROOT);
                }
            }
            // Paper RelativeLoadOrder: BEFORE = dependency loads before this plugin (depend/softdepend);
            // AFTER = dependency loads after this plugin (Bukkit loadbefore, never also in depend).
            if ("AFTER".equals(loadOrder)) {
                before.add(name);
            } else if (required) {
                depend.add(name);
            } else {
                soft.add(name);
            }
        }
    }
}
