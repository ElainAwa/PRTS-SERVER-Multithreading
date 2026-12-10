/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.scoreboard.Team.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.scoreboard.Team.class, remap = false)
public interface PaperTeamApiMixin {

    public default net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void displayName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component prefix() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void prefix(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component suffix() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void suffix(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasColor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.format.TextColor color() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void color(net.kyori.adventure.text.format.NamedTextColor arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addEntities(org.bukkit.entity.Entity... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addEntities(
            java.util.Collection<org.bukkit.entity.Entity> arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addEntries(
            java.lang.String... arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addEntries(
            java.util.Collection<java.lang.String> arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean removeEntities(
            org.bukkit.entity.Entity... arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean removeEntities(
            java.util.Collection<org.bukkit.entity.Entity> arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean removeEntries(
            java.lang.String... arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean removeEntries(
            java.util.Collection<java.lang.String> arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addEntity(
            org.bukkit.entity.Entity arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean removeEntity(
            org.bukkit.entity.Entity arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasEntity(
            org.bukkit.entity.Entity arg0) throws java.lang.IllegalStateException, java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
