/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Player.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Player.class, remap = false)
public interface PaperPlayerApiMixin {

    public default net.kyori.adventure.identity.Identity identity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.Iterable<? extends net.kyori.adventure.bossbar.BossBar> activeBossBars() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void displayName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void playerListName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component playerListName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component playerListHeader() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component playerListFooter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.net.InetSocketAddress getHAProxyAddress() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void kick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void kick(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void kick(
            net.kyori.adventure.text.Component arg0, org.bukkit.event.player.PlayerKickEvent.Cause arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMultiBlockChange(
            java.util.Map<? extends io.papermc.paper.math.Position, org.bukkit.block.data.BlockData> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMultiBlockChange(
            java.util.Map<? extends io.papermc.paper.math.Position, org.bukkit.block.data.BlockData> arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendSignChange(
            org.bukkit.Location arg0, java.util.List<? extends net.kyori.adventure.text.Component> arg1) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendSignChange(
            org.bukkit.Location arg0, java.util.List<? extends net.kyori.adventure.text.Component> arg1, org.bukkit.DyeColor arg2) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendSignChange(
            org.bukkit.Location arg0, java.util.List<? extends net.kyori.adventure.text.Component> arg1, boolean arg2) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendSignChange(
            org.bukkit.Location arg0, java.util.List<? extends net.kyori.adventure.text.Component> arg1, org.bukkit.DyeColor arg2, boolean arg3) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showWinScreen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasSeenWinScreen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasSeenWinScreen(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerFull(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerFull(java.lang.String arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerFull(java.lang.String arg0, java.util.Date arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerFull(
            java.lang.String arg0, java.util.Date arg1, java.lang.String arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0, java.lang.String arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0, java.util.Date arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0, java.util.Date arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(java.lang.String arg0, java.util.Date arg1, java.lang.String arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayerIP(
            java.lang.String arg0, java.util.Date arg1, java.lang.String arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendActionBar(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendActionBar(char arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendActionBar(net.md_5.bungee.api.chat.BaseComponent... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(net.md_5.bungee.api.chat.BaseComponent... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(
            net.md_5.bungee.api.ChatMessageType arg0, net.md_5.bungee.api.chat.BaseComponent... arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent[] arg0, net.md_5.bungee.api.chat.BaseComponent[] arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent arg0, net.md_5.bungee.api.chat.BaseComponent arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTitleTimes(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSubtitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSubtitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showTitle(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showTitle(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showTitle(
            net.md_5.bungee.api.chat.BaseComponent[] arg0, net.md_5.bungee.api.chat.BaseComponent[] arg1, int arg2, int arg3, int arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showTitle(
            net.md_5.bungee.api.chat.BaseComponent arg0, net.md_5.bungee.api.chat.BaseComponent arg1, int arg2, int arg3, int arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendTitle(com.destroystokyo.paper.Title arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void updateTitle(com.destroystokyo.paper.Title arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void hideTitle() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void giveExp(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int applyMending(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int calculateTotalExperiencePoints() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setExperienceLevelAndProgress(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getExperiencePointsNeededForNextLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setFlyingFallDamage(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.util.TriState hasFlyingFallDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isListed(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean unlistPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean listPlayer(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(java.lang.String arg0, byte[] arg1, net.kyori.adventure.text.Component arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(
            java.lang.String arg0, byte[] arg1, net.kyori.adventure.text.Component arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(
            java.util.UUID arg0, java.lang.String arg1, byte[] arg2, net.kyori.adventure.text.Component arg3, boolean arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(java.lang.String arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(java.lang.String arg0, java.lang.String arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(
            java.lang.String arg0, java.lang.String arg1, boolean arg2, net.kyori.adventure.text.Component arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResourcePack(
            java.util.UUID arg0, java.lang.String arg1, java.lang.String arg2, net.kyori.adventure.text.Component arg3, boolean arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.event.player.PlayerResourcePackStatusEvent.Status getResourcePackStatus() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getResourcePackHash() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasResourcePack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Locale locale() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean getAffectsSpawning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setAffectsSpawning(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getSimulationDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSimulationDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getNoTickViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setNoTickViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getSendViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSendViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.event.HoverEvent<net.kyori.adventure.text.event.HoverEvent.ShowEntity> asHoverEvent(
            java.util.function.UnaryOperator<net.kyori.adventure.text.event.HoverEvent.ShowEntity> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getCooldownPeriod() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getCooledAttackStrength(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T> T getClientOption(com.destroystokyo.paper.ClientOption<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Firework boostElytra(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendOpLevel(byte arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addAdditionalChatCompletions(java.util.Collection<java.lang.String> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void removeAdditionalChatCompletions(java.util.Collection<java.lang.String> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getClientBrandName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRotation(float arg0, float arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(double arg0, double arg1, double arg2, io.papermc.paper.entity.LookAnchor arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(io.papermc.paper.math.Position arg0, io.papermc.paper.entity.LookAnchor arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(
            org.bukkit.entity.Entity arg0, io.papermc.paper.entity.LookAnchor arg1, io.papermc.paper.entity.LookAnchor arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showElderGuardian() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void showElderGuardian(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getWardenWarningCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWardenWarningCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getWardenTimeSinceLastWarning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWardenTimeSinceLastWarning(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getWardenWarningLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWardenWarningLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void increaseWardenWarningLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.time.Duration getIdleDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetIdleDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<java.lang.Long> getSentChunkKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.Chunk> getSentChunks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isChunkSent(org.bukkit.Chunk arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isChunkSent(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendEntityEffect(org.bukkit.EntityEffect arg0, org.bukkit.entity.Entity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
