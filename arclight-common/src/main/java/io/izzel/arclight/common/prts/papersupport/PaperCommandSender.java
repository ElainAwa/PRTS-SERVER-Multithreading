/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

final class PaperCommandSender implements CommandSender {

    private final Consumer<? super Component> feedback;
    private final PermissibleBase permissions = new PermissibleBase(this);

    PaperCommandSender(Consumer<? super Component> feedback) {
        this.feedback = feedback;
    }

    @Override
    public void sendMessage(String message) {
        this.feedback.accept(PaperAdventure.readText(message));
    }

    @Override
    public void sendMessage(String... messages) {
        for (String message : messages) {
            this.sendMessage(message);
        }
    }

    @Override
    public void sendMessage(UUID sender, String message) {
        this.sendMessage(message);
    }

    @Override
    public void sendMessage(UUID sender, String... messages) {
        this.sendMessage(messages);
    }

    @Override
    public void sendMessage(Component message) {
        this.feedback.accept(message);
    }

    @Override
    public String getName() {
        return "PaperCommandSender";
    }

    @Override
    public Component name() {
        return Component.text(this.getName());
    }

    @Override
    public Server getServer() {
        return Bukkit.getServer();
    }

    @Override
    public Spigot spigot() {
        return new Spigot();
    }

    @Override
    public boolean isPermissionSet(String name) {
        return this.permissions.isPermissionSet(name);
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return this.permissions.isPermissionSet(perm);
    }

    @Override
    public boolean hasPermission(String name) {
        return this.permissions.hasPermission(name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return this.permissions.hasPermission(perm);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return this.permissions.addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return this.permissions.addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value, int ticks) {
        return this.permissions.addAttachment(plugin, name, value, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return this.permissions.addAttachment(plugin, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        this.permissions.removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        this.permissions.recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return this.permissions.getEffectivePermissions();
    }

    @Override
    public boolean isOp() {
        return true;
    }

    @Override
    public void setOp(boolean value) {
    }
}
