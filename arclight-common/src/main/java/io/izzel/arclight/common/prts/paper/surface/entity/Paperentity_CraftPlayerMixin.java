/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.prts.papersupport.PaperAdventure;
import io.izzel.arclight.common.prts.papersupport.PaperPlayers;
import net.kyori.adventure.text.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.lang.reflect.Field;

@Mixin(value = CraftPlayer.class, remap = false)
public abstract class Paperentity_CraftPlayerMixin {

    @Shadow
    public abstract ServerPlayer getHandle();

    private CraftPlayer self() {
        return (CraftPlayer) (Object) this;
    }

    public java.lang.Iterable activeBossBars() {
        // Adventure boss bars are not shown on this server, so the active set stays empty.
        return java.util.Set.of();
    }

    public void addAdditionalChatCompletions(java.util.Collection completions) {
        PaperPlayers.addAdditionalChatCompletions(this.self(), completions);
    }

    public int applyMending(int amount) {
        return PaperPlayers.applyMending(this.self(), amount);
    }

    public int calculateTotalExperiencePoints() {
        return PaperPlayers.calculateTotalExperiencePoints(this.self());
    }

    public Component displayName() {
        Component name = PaperAdventure.readText(((CraftPlayer) (Object) this).getDisplayName());
        return name == null ? Component.empty() : name;
    }

    public void displayName(Component name) {
        ((CraftPlayer) (Object) this).setDisplayName(name == null ? null : PaperAdventure.writeText(name));
    }

    public boolean getAffectsSpawning() {
        return PaperPlayers.getAffectsSpawning(this.self());
    }

    public java.lang.String getClientBrandName() {
        return PaperPlayers.getClientBrandName(this.self());
    }

    public java.lang.Object getClientOption(com.destroystokyo.paper.ClientOption option) {
        return PaperPlayers.getClientOption(this.self(), option);
    }

    public float getCooldownPeriod() {
        return PaperPlayers.getCooldownPeriod(this.self());
    }

    public float getCooledAttackStrength(float adjustTicks) {
        return PaperPlayers.getCooledAttackStrength(this.self(), adjustTicks);
    }

    public int getExperiencePointsNeededForNextLevel() {
        return PaperPlayers.getExperiencePointsNeededForNextLevel(this.self());
    }

    public int getProtocolVersion() {
        return PaperPlayers.getProtocolVersion(this.self());
    }

    public java.net.InetSocketAddress getVirtualHost() {
        return PaperPlayers.getVirtualHost(this.self());
    }

    public java.net.InetSocketAddress getHAProxyAddress() {
        return PaperPlayers.getHAProxyAddress(this.self());
    }

    public java.time.Duration getIdleDuration() {
        return PaperPlayers.getIdleDuration(this.self());
    }

    public long getLastLogin() {
        return PaperPlayers.getLastLogin(this.self());
    }

    public long getLastSeen() {
        return ((CraftPlayer) (Object) this).getLastPlayed();
    }

    public org.bukkit.event.player.PlayerResourcePackStatusEvent.Status getResourcePackStatus() {
        return PaperPlayers.getResourcePackStatus(this.self());
    }

    public int getSendViewDistance() {
        return PaperPlayers.getSendViewDistance(this.self());
    }

    public java.util.Set getSentChunkKeys() {
        return PaperPlayers.getSentChunkKeys(this.self());
    }

    public java.util.Set getSentChunks() {
        return PaperPlayers.getSentChunks(this.self());
    }

    public int getSimulationDistance() {
        return PaperPlayers.getSimulationDistance(this.self());
    }

    public int getViewDistance() {
        return PaperPlayers.getViewDistance(this.self());
    }

    public int getWardenTimeSinceLastWarning() {
        return PaperPlayers.getWardenTimeSinceLastWarning(this.self());
    }

    public int getWardenWarningCooldown() {
        return PaperPlayers.getWardenWarningCooldown(this.self());
    }

    public int getWardenWarningLevel() {
        return PaperPlayers.getWardenWarningLevel(this.self());
    }

    public void giveExp(int exp, boolean applyMending) {
        PaperPlayers.giveExp(this.self(), exp, applyMending);
    }

    public net.kyori.adventure.util.TriState hasFlyingFallDamage() {
        return PaperPlayers.hasFlyingFallDamage(this.self());
    }

    public boolean hasSeenWinScreen() {
        return PaperPlayers.hasSeenWinScreen(this.self());
    }

    public void hideTitle() {
        PaperPlayers.hideTitle(this.self());
    }

    public void increaseWardenWarningLevel() {
        PaperPlayers.increaseWardenWarningLevel(this.self());
    }

    public boolean isChunkSent(long chunkKey) {
        return PaperPlayers.isChunkSent(this.self(), chunkKey);
    }

    public boolean isConnected() {
        ServerPlayer handle = this.getHandle();
        return handle.connection != null && !handle.hasDisconnected();
    }

    public boolean isListed(org.bukkit.entity.Player other) {
        return PaperPlayers.isListed(this.self(), other);
    }

    public void kick() {
        PaperPlayers.kick(this.self());
    }

    public void kick(net.kyori.adventure.text.Component message) {
        PaperPlayers.kick(this.self(), message);
    }

    public void kick(net.kyori.adventure.text.Component message, org.bukkit.event.player.PlayerKickEvent.Cause cause) {
        PaperPlayers.kick(this.self(), message, cause);
    }

    public boolean listPlayer(org.bukkit.entity.Player other) {
        return PaperPlayers.listPlayer(this.self(), other);
    }

    public java.util.Locale locale() {
        return PaperPlayers.locale(this.self());
    }

    public void lookAt(double x, double y, double z, io.papermc.paper.entity.LookAnchor anchor) {
        PaperPlayers.lookAt(this.self(), x, y, z, anchor);
    }

    public void lookAt(
            org.bukkit.entity.Entity entity,
            io.papermc.paper.entity.LookAnchor playerAnchor,
            io.papermc.paper.entity.LookAnchor entityAnchor
    ) {
        PaperPlayers.lookAt(this.self(), entity, playerAnchor, entityAnchor);
    }

    public net.kyori.adventure.text.Component playerListFooter() {
        return PaperPlayers.playerListFooter(this.self());
    }

    public Component playerListHeader() {
        return PaperPlayers.playerListHeader(this.self());
    }

    public Component playerListName() {
        net.minecraft.network.chat.Component listName = listName(this.getHandle());
        if (listName == null) {
            return Component.text(((CraftPlayer) (Object) this).getName());
        }
        Component read = PaperAdventure.toAdventure(listName);
        return read == null ? Component.empty() : read;
    }

    public void playerListName(Component name) {
        ServerPlayer handle = this.getHandle();
        listName(handle, name == null ? null : PaperAdventure.toVanilla(name));
        ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(
            ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, handle);
        CraftPlayer self = (CraftPlayer) (Object) this;
        for (ServerPlayer player : handle.server.getPlayerList().getPlayers()) {
            if (((ServerPlayerBridge) player).bridge$getBukkitEntity().canSee(self)) {
                player.connection.send(packet);
            }
        }
    }

    private static net.minecraft.network.chat.Component listName(ServerPlayer handle) {
        try {
            // The list name field is contributed by the player mixin, so the compile-time type lacks it.
            return (net.minecraft.network.chat.Component) handle.getClass().getField("listName").get(handle);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Player list name is not available", e);
        }
    }

    private static void listName(ServerPlayer handle, net.minecraft.network.chat.Component listName) {
        try {
            Field field = handle.getClass().getField("listName");
            field.set(handle, listName);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Player list name is not available", e);
        }
    }

    public void removeAdditionalChatCompletions(java.util.Collection completions) {
        PaperPlayers.removeAdditionalChatCompletions(this.self(), completions);
    }

    public void resetCooldown() {
        PaperPlayers.resetCooldown(this.self());
    }

    public void resetIdleDuration() {
        PaperPlayers.resetIdleDuration(this.self());
    }

    public void sendActionBar(char alternateChar, java.lang.String message) {
        PaperPlayers.sendActionBar(this.self(), alternateChar, message);
    }

    public void sendActionBar(java.lang.String message) {
        PaperPlayers.sendActionBar(this.self(), message);
    }

    public void sendActionBar(net.md_5.bungee.api.chat.BaseComponent[] message) {
        PaperPlayers.sendActionBar(this.self(), message);
    }

    public void sendEntityEffect(org.bukkit.EntityEffect effect, org.bukkit.entity.Entity target) {
        PaperPlayers.sendEntityEffect(this.self(), effect, target);
    }

    public void sendMultiBlockChange(java.util.Map changes) {
        PaperPlayers.sendMultiBlockChange(this.self(), changes);
    }

    public void sendOpLevel(byte level) {
        PaperPlayers.sendOpLevel(this.self(), level);
    }

    public void sendSignChange(
            org.bukkit.Location location,
            java.util.List lines,
            org.bukkit.DyeColor dyeColor,
            boolean glowing
    ) {
        PaperPlayers.sendSignChange(this.self(), location, lines, dyeColor, glowing);
    }

    public void sendTitle(com.destroystokyo.paper.Title title) {
        PaperPlayers.sendTitle(this.self(), title);
    }

    public void setAffectsSpawning(boolean affects) {
        PaperPlayers.setAffectsSpawning(this.self(), affects);
    }

    public void setExperienceLevelAndProgress(int totalExperience) {
        PaperPlayers.setExperienceLevelAndProgress(this.self(), totalExperience);
    }

    public void setFlyingFallDamage(net.kyori.adventure.util.TriState flyingFallDamage) {
        PaperPlayers.setFlyingFallDamage(this.self(), flyingFallDamage);
    }

    public void setHasSeenWinScreen(boolean seen) {
        PaperPlayers.setHasSeenWinScreen(this.self(), seen);
    }

    public void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent header,
            net.md_5.bungee.api.chat.BaseComponent footer
    ) {
        PaperPlayers.setPlayerListHeaderFooter(this.self(), header, footer);
    }

    public void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent[] header,
            net.md_5.bungee.api.chat.BaseComponent[] footer
    ) {
        PaperPlayers.setPlayerListHeaderFooter(this.self(), header, footer);
    }

    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile profile) {
        PaperPlayers.setPlayerProfile(this.self(), profile);
    }

    public void setResourcePack(
            java.util.UUID id,
            java.lang.String url,
            byte[] hash,
            net.kyori.adventure.text.Component prompt,
            boolean force
    ) {
        PaperPlayers.setResourcePack(this.self(), id, url, hash, prompt, force);
    }

    public void setSendViewDistance(int viewDistance) {
        PaperPlayers.setViewDistance(this.self(), viewDistance);
    }

    public void setSimulationDistance(int simulationDistance) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent subtitle) {
        PaperPlayers.setSubtitle(this.self(), subtitle);
    }

    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent[] subtitle) {
        PaperPlayers.setSubtitle(this.self(), subtitle);
    }

    public void setTitleTimes(int fadeIn, int stay, int fadeOut) {
        PaperPlayers.setTitleTimes(this.self(), fadeIn, stay, fadeOut);
    }

    public void setViewDistance(int viewDistance) {
        PaperPlayers.setViewDistance(this.self(), viewDistance);
    }

    public void setWardenTimeSinceLastWarning(int time) {
        PaperPlayers.setWardenTimeSinceLastWarning(this.self(), time);
    }

    public void setWardenWarningCooldown(int cooldown) {
        PaperPlayers.setWardenWarningCooldown(this.self(), cooldown);
    }

    public void setWardenWarningLevel(int warningLevel) {
        PaperPlayers.setWardenWarningLevel(this.self(), warningLevel);
    }

    public void showElderGuardian(boolean silent) {
        PaperPlayers.showElderGuardian(this.self(), silent);
    }

    public void showTitle(net.md_5.bungee.api.chat.BaseComponent title) {
        PaperPlayers.showTitle(this.self(), title);
    }

    public void showTitle(
            net.md_5.bungee.api.chat.BaseComponent title,
            net.md_5.bungee.api.chat.BaseComponent subtitle,
            int fadeIn,
            int stay,
            int fadeOut
    ) {
        PaperPlayers.showTitle(
            this.self(),
            new net.md_5.bungee.api.chat.BaseComponent[] {title},
            new net.md_5.bungee.api.chat.BaseComponent[] {subtitle},
            fadeIn,
            stay,
            fadeOut
        );
    }

    public void showTitle(net.md_5.bungee.api.chat.BaseComponent[] title) {
        PaperPlayers.showTitle(this.self(), title);
    }

    public void showTitle(
            net.md_5.bungee.api.chat.BaseComponent[] title,
            net.md_5.bungee.api.chat.BaseComponent[] subtitle,
            int fadeIn,
            int stay,
            int fadeOut
    ) {
        PaperPlayers.showTitle(this.self(), title, subtitle, fadeIn, stay, fadeOut);
    }

    public void showWinScreen() {
        PaperPlayers.showWinScreen(this.self());
    }

    public boolean unlistPlayer(org.bukkit.entity.Player other) {
        return PaperPlayers.unlistPlayer(this.self(), other);
    }

    public void updateTitle(com.destroystokyo.paper.Title title) {
        PaperPlayers.updateTitle(this.self(), title);
    }
}
