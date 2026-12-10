/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ServerBuildInfo {
    net.kyori.adventure.key.Key BRAND_PAPER_ID = null;

    public static io.papermc.paper.ServerBuildInfo buildInfo() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.key.Key brandId();

    public boolean isBrandCompatible(net.kyori.adventure.key.Key arg0);

    public java.lang.String brandName();

    public java.lang.String minecraftVersionId();

    public java.lang.String minecraftVersionName();

    public java.util.OptionalInt buildNumber();

    public java.time.Instant buildTime();

    public java.util.Optional<java.lang.String> gitBranch();

    public java.util.Optional<java.lang.String> gitCommit();

    public java.lang.String asString(io.papermc.paper.ServerBuildInfo.StringRepresentation arg0);

    public enum StringRepresentation {
        VERSION_SIMPLE,
        VERSION_FULL;

    }
}
