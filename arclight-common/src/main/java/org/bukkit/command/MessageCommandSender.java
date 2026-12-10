/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.command;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface MessageCommandSender extends org.bukkit.command.CommandSender {

    public default void sendMessage(java.lang.String[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(java.util.UUID arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(java.util.UUID arg0, java.lang.String[] arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Server getServer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component name() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOp() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setOp(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isPermissionSet(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isPermissionSet(org.bukkit.permissions.Permission arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasPermission(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasPermission(org.bukkit.permissions.Permission arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.permissions.PermissionAttachment addAttachment(org.bukkit.plugin.Plugin arg0, java.lang.String arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.permissions.PermissionAttachment addAttachment(org.bukkit.plugin.Plugin arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.permissions.PermissionAttachment addAttachment(org.bukkit.plugin.Plugin arg0, java.lang.String arg1, boolean arg2, int arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.permissions.PermissionAttachment addAttachment(org.bukkit.plugin.Plugin arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void removeAttachment(org.bukkit.permissions.PermissionAttachment arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void recalculatePermissions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.permissions.PermissionAttachmentInfo> getEffectivePermissions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.command.CommandSender.Spigot spigot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
