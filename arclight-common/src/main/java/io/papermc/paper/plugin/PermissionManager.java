/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PermissionManager {

    public org.bukkit.permissions.Permission getPermission(java.lang.String arg0);

    public void addPermission(org.bukkit.permissions.Permission arg0);

    public void removePermission(org.bukkit.permissions.Permission arg0);

    public void removePermission(java.lang.String arg0);

    public java.util.Set<org.bukkit.permissions.Permission> getDefaultPermissions(boolean arg0);

    public void recalculatePermissionDefaults(org.bukkit.permissions.Permission arg0);

    public void subscribeToPermission(java.lang.String arg0, org.bukkit.permissions.Permissible arg1);

    public void unsubscribeFromPermission(java.lang.String arg0, org.bukkit.permissions.Permissible arg1);

    public java.util.Set<org.bukkit.permissions.Permissible> getPermissionSubscriptions(java.lang.String arg0);

    public void subscribeToDefaultPerms(boolean arg0, org.bukkit.permissions.Permissible arg1);

    public void unsubscribeFromDefaultPerms(boolean arg0, org.bukkit.permissions.Permissible arg1);

    public java.util.Set<org.bukkit.permissions.Permissible> getDefaultPermSubscriptions(boolean arg0);

    public java.util.Set<org.bukkit.permissions.Permission> getPermissions();

    public void addPermissions(java.util.List<org.bukkit.permissions.Permission> arg0);

    public void clearPermissions();
}
