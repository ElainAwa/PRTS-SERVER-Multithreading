/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.prts.paper.adventure.PaperAdventure;
import io.izzel.arclight.common.prts.paper.chat.PaperJoinMessages;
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

    public java.lang.Iterable activeBossBars() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addAdditionalChatCompletions(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int applyMending(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int calculateTotalExperiencePoints() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public Component displayName() {
        Component name = PaperJoinMessages.read(((CraftPlayer) (Object) this).getDisplayName());
        return name == null ? Component.empty() : name;
    }

    public void displayName(Component arg0) {
        ((CraftPlayer) (Object) this).setDisplayName(arg0 == null ? null : PaperJoinMessages.write(arg0));
    }

    public boolean getAffectsSpawning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getClientBrandName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Object getClientOption(com.destroystokyo.paper.ClientOption arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getCooldownPeriod() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getCooledAttackStrength(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getExperiencePointsNeededForNextLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.net.InetSocketAddress getHAProxyAddress() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.time.Duration getIdleDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long getLastLogin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long getLastSeen() {
        return ((CraftPlayer) (Object) this).getLastPlayed();
    }

    public org.bukkit.event.player.PlayerResourcePackStatusEvent.Status getResourcePackStatus() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSendViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getSentChunkKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getSentChunks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSimulationDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getWardenTimeSinceLastWarning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getWardenWarningCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getWardenWarningLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void giveExp(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.util.TriState hasFlyingFallDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasSeenWinScreen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void hideTitle() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void increaseWardenWarningLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isChunkSent(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isConnected() {
        ServerPlayer handle = this.getHandle();
        return handle.connection != null && !handle.hasDisconnected();
    }

    public boolean isListed(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void kick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void kick(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void kick(net.kyori.adventure.text.Component arg0, org.bukkit.event.player.PlayerKickEvent.Cause arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean listPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Locale locale() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(double arg0, double arg1, double arg2, io.papermc.paper.entity.LookAnchor arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(
            org.bukkit.entity.Entity arg0,
            io.papermc.paper.entity.LookAnchor arg1,
            io.papermc.paper.entity.LookAnchor arg2
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component playerListFooter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public Component playerListHeader() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public Component playerListName() {
        net.minecraft.network.chat.Component listName = listName(this.getHandle());
        if (listName == null) {
            return Component.text(((CraftPlayer) (Object) this).getName());
        }
        Component read = PaperAdventure.toAdventure(listName);
        return read == null ? Component.empty() : read;
    }

    public void playerListName(Component arg0) {
        ServerPlayer handle = this.getHandle();
        listName(handle, arg0 == null ? null : PaperAdventure.toVanilla(arg0));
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

    public void removeAdditionalChatCompletions(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetIdleDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendActionBar(char arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendActionBar(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendActionBar(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendEntityEffect(org.bukkit.EntityEffect arg0, org.bukkit.entity.Entity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendMultiBlockChange(java.util.Map arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendOpLevel(byte arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendSignChange(org.bukkit.Location arg0, java.util.List arg1, org.bukkit.DyeColor arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendTitle(com.destroystokyo.paper.Title arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAffectsSpawning(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setExperienceLevelAndProgress(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFlyingFallDamage(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasSeenWinScreen(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent arg0,
            net.md_5.bungee.api.chat.BaseComponent arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent[] arg0,
            net.md_5.bungee.api.chat.BaseComponent[] arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setResourcePack(
            java.util.UUID arg0,
            java.lang.String arg1,
            byte[] arg2,
            net.kyori.adventure.text.Component arg3,
            boolean arg4
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSendViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSimulationDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTitleTimes(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWardenTimeSinceLastWarning(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWardenWarningCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWardenWarningLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void showElderGuardian(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void showTitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void showTitle(
            net.md_5.bungee.api.chat.BaseComponent arg0,
            net.md_5.bungee.api.chat.BaseComponent arg1,
            int arg2,
            int arg3,
            int arg4
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void showTitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void showTitle(
            net.md_5.bungee.api.chat.BaseComponent[] arg0,
            net.md_5.bungee.api.chat.BaseComponent[] arg1,
            int arg2,
            int arg3,
            int arg4
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void showWinScreen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean unlistPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void updateTitle(com.destroystokyo.paper.Title arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
