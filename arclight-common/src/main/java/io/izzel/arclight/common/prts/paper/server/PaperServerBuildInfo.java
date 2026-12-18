/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.server;

import io.papermc.paper.ServerBuildInfo;
import net.kyori.adventure.key.Key;
import net.minecraft.SharedConstants;

import java.io.InputStream;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

// Paper Bukkit.setServer reads ServerBuildInfo through ServiceLoader. The API jar ships no provider.
public final class PaperServerBuildInfo implements ServerBuildInfo {

    private static final Key BRAND_ID = Key.key("arclight", "arclight");
    private static final String BRAND_NAME = "Arclight";
    private static final DateTimeFormatter BUILD_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String minecraftVersionId;
    private final String minecraftVersionName;
    private final Instant buildTime;
    private final Optional<String> gitCommit;

    public PaperServerBuildInfo() {
        this.minecraftVersionId = SharedConstants.getCurrentVersion().getId();
        this.minecraftVersionName = SharedConstants.getCurrentVersion().getName();
        Manifest manifest = readManifest();
        this.buildTime = readBuildTime(manifest);
        this.gitCommit = readGitCommit(manifest);
    }

    @Override
    public Key brandId() {
        return BRAND_ID;
    }

    @Override
    public boolean isBrandCompatible(Key brandId) {
        return BRAND_ID.equals(brandId);
    }

    @Override
    public String brandName() {
        return BRAND_NAME;
    }

    @Override
    public String minecraftVersionId() {
        return this.minecraftVersionId;
    }

    @Override
    public String minecraftVersionName() {
        return this.minecraftVersionName;
    }

    @Override
    public OptionalInt buildNumber() {
        return OptionalInt.empty();
    }

    @Override
    public Instant buildTime() {
        return this.buildTime;
    }

    @Override
    public Optional<String> gitBranch() {
        return Optional.empty();
    }

    @Override
    public Optional<String> gitCommit() {
        return this.gitCommit;
    }

    @Override
    public String asString(StringRepresentation representation) {
        StringBuilder text = new StringBuilder();
        text.append(this.minecraftVersionId);
        text.append('-');
        text.append("DEV");
        if (this.gitCommit.isPresent()) {
            text.append('-');
            text.append(this.gitCommit.get());
        }
        if (representation == StringRepresentation.VERSION_FULL) {
            text.append(' ');
            text.append('(');
            text.append(this.buildTime.truncatedTo(ChronoUnit.SECONDS));
            text.append(')');
        }
        return text.toString();
    }

    private static Manifest readManifest() {
        if (PaperServerBuildInfo.class.getProtectionDomain().getCodeSource() == null) {
            return null;
        }
        URL location = PaperServerBuildInfo.class.getProtectionDomain().getCodeSource().getLocation();
        if (location == null) {
            return null;
        }
        try (InputStream stream = new URL("jar:" + location + "!/META-INF/MANIFEST.MF").openStream()) {
            return new Manifest(stream);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Instant readBuildTime(Manifest manifest) {
        String stamp = attribute(manifest, "Implementation-Timestamp");
        if (stamp == null) {
            return Instant.EPOCH;
        }
        try {
            return LocalDateTime.parse(stamp, BUILD_STAMP).toInstant(ZoneOffset.UTC);
        } catch (Exception ignored) {
            return Instant.EPOCH;
        }
    }

    private static Optional<String> readGitCommit(Manifest manifest) {
        String commit = attribute(manifest, "Git-Commit");
        if (commit != null) {
            return Optional.of(commit);
        }
        String version = attribute(manifest, Attributes.Name.IMPLEMENTATION_VERSION.toString());
        if (version == null) {
            return Optional.empty();
        }
        int plus = version.lastIndexOf('+');
        if (plus < 0 || plus == version.length() - 1) {
            return Optional.empty();
        }
        return Optional.of(version.substring(plus + 1));
    }

    private static String attribute(Manifest manifest, String name) {
        if (manifest == null) {
            return null;
        }
        String value = manifest.getMainAttributes().getValue(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }
}
