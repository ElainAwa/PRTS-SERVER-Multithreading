/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.Title;
import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.monster.warden.WardenSpawnTrackerBridge;
import io.papermc.paper.entity.LookAnchor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.monster.warden.WardenSpawnTracker;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import org.bukkit.DyeColor;
import org.bukkit.EntityEffect;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.craftbukkit.v.util.CraftChatMessage;
import org.bukkit.entity.Entity;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerItemMendEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class PaperPlayers {

    private PaperPlayers() {
    }

    public static void addAdditionalChatCompletions(CraftPlayer player, Collection<String> completions) {
        send(player, new ClientboundCustomChatCompletionsPacket(
            ClientboundCustomChatCompletionsPacket.Action.ADD, new ArrayList<>(completions)));
    }

    public static void removeAdditionalChatCompletions(CraftPlayer player, Collection<String> completions) {
        send(player, new ClientboundCustomChatCompletionsPacket(
            ClientboundCustomChatCompletionsPacket.Action.REMOVE, new ArrayList<>(completions)));
    }

    public static int applyMending(CraftPlayer player, int amount) {
        ServerPlayer handle = player.getHandle();
        Optional<EnchantedItemInUse> stackEntry = EnchantmentHelper.getRandomItemWith(
            EnchantmentEffectComponents.REPAIR_WITH_XP, handle, net.minecraft.world.item.ItemStack::isDamaged);
        net.minecraft.world.item.ItemStack itemstack = stackEntry.map(EnchantedItemInUse::itemStack)
            .orElse(net.minecraft.world.item.ItemStack.EMPTY);
        if (!itemstack.isEmpty()) {
            ExperienceOrb orb = new ExperienceOrb(handle.level(), handle.getX(), handle.getY(), handle.getZ(), amount);
            int possibleDurabilityFromXp = EnchantmentHelper.modifyDurabilityToRepairFromXp(
                handle.serverLevel(), itemstack, amount);
            int repair = Math.min(possibleDurabilityFromXp, itemstack.getDamageValue());
            int consumed = repair > 0 && possibleDurabilityFromXp > 0 ? repair * amount / possibleDurabilityFromXp : 0;
            PlayerItemMendEvent event = CraftEventFactory.callPlayerItemMendEvent(
                handle, orb, itemstack, stackEntry.get().inSlot(), repair);
            repair = event.getRepairAmount();
            orb.discard();
            if (!event.isCancelled()) {
                amount -= consumed;
                itemstack.setDamageValue(itemstack.getDamageValue() - repair);
            }
        }
        return amount;
    }

    public static int calculateTotalExperiencePoints(CraftPlayer player) {
        return pointsForLevel(player.getLevel())
            + Math.round(player.getExperiencePointsNeededForNextLevel() * player.getExp());
    }

    public static float getCooldownPeriod(CraftPlayer player) {
        return player.getHandle().getCurrentItemAttackStrengthDelay();
    }

    public static float getCooledAttackStrength(CraftPlayer player, float adjustTicks) {
        return player.getHandle().getAttackStrengthScale(adjustTicks);
    }

    public static int getExperiencePointsNeededForNextLevel(CraftPlayer player) {
        return player.getHandle().getXpNeededForNextLevel();
    }

    public static Duration getIdleDuration(CraftPlayer player) {
        return Duration.ofMillis(net.minecraft.Util.getMillis() - player.getHandle().getLastActionTime());
    }

    public static int getSendViewDistance(CraftPlayer player) {
        return player.getWorld().getSendViewDistance();
    }

    public static int getSimulationDistance(CraftPlayer player) {
        return player.getWorld().getSimulationDistance();
    }

    public static int getViewDistance(CraftPlayer player) {
        return player.getWorld().getViewDistance();
    }

    public static int getWardenTimeSinceLastWarning(CraftPlayer player) {
        WardenSpawnTrackerBridge tracker = warden(player);
        return tracker == null ? 0 : tracker.bridge$getTicksSinceLastWarning();
    }

    public static int getWardenWarningCooldown(CraftPlayer player) {
        WardenSpawnTrackerBridge tracker = warden(player);
        return tracker == null ? 0 : tracker.bridge$getCooldownTicks();
    }

    public static int getWardenWarningLevel(CraftPlayer player) {
        return player.getHandle().getWardenSpawnTracker().map(WardenSpawnTracker::getWarningLevel).orElse(0);
    }

    public static void giveExp(CraftPlayer player, int exp, boolean applyMending) {
        if (applyMending) {
            exp = applyMending(player, exp);
        }
        player.getHandle().giveExperiencePoints(exp);
    }

    public static boolean hasSeenWinScreen(CraftPlayer player) {
        return player.getHandle().seenCredits;
    }

    public static void hideTitle(CraftPlayer player) {
        send(player, new ClientboundClearTitlesPacket(false));
    }

    public static void increaseWardenWarningLevel(CraftPlayer player) {
        WardenSpawnTrackerBridge tracker = warden(player);
        if (tracker != null) {
            tracker.bridge$increaseWarningLevel();
        }
    }

    public static void kick(CraftPlayer player) {
        player.kickPlayer(null);
    }

    public static void kick(CraftPlayer player, net.kyori.adventure.text.Component message) {
        kick(player, message, PlayerKickEvent.Cause.PLUGIN);
    }

    public static void kick(
            CraftPlayer player,
            net.kyori.adventure.text.Component message,
            PlayerKickEvent.Cause cause
    ) {
        player.kickPlayer(message == null ? null : PaperAdventure.writeText(message));
    }

    public static Locale locale(CraftPlayer player) {
        String locale = player.getLocale();
        if (locale == null || locale.isEmpty()) {
            return Locale.US;
        }
        return Locale.forLanguageTag(locale.replace('_', '-'));
    }

    public static void lookAt(CraftPlayer player, double x, double y, double z, LookAnchor anchor) {
        player.getHandle().lookAt(toNms(anchor), new Vec3(x, y, z));
    }

    public static void lookAt(CraftPlayer player, Entity entity, LookAnchor playerAnchor, LookAnchor entityAnchor) {
        player.getHandle().lookAt(toNms(playerAnchor), ((CraftEntity) entity).getHandle(), toNms(entityAnchor));
    }

    public static net.kyori.adventure.text.Component playerListFooter(CraftPlayer player) {
        net.kyori.adventure.text.Component footer = PaperAdventure.readText(player.getPlayerListFooter());
        return footer == null ? net.kyori.adventure.text.Component.empty() : footer;
    }

    public static net.kyori.adventure.text.Component playerListHeader(CraftPlayer player) {
        net.kyori.adventure.text.Component header = PaperAdventure.readText(player.getPlayerListHeader());
        return header == null ? net.kyori.adventure.text.Component.empty() : header;
    }

    public static void resetCooldown(CraftPlayer player) {
        player.getHandle().resetAttackStrengthTicker();
    }

    public static void resetIdleDuration(CraftPlayer player) {
        player.getHandle().resetLastActionTime();
    }

    public static void sendActionBar(CraftPlayer player, String message) {
        if (message == null || message.isEmpty()) {
            return;
        }
        send(player, new ClientboundSetActionBarTextPacket(CraftChatMessage.fromStringOrEmpty(message)));
    }

    public static void sendActionBar(CraftPlayer player, char alternateChar, String message) {
        if (message == null) {
            return;
        }
        send(player, new ClientboundSetActionBarTextPacket(
            CraftChatMessage.fromStringOrEmpty(message.replace(alternateChar, '\u00a7'))));
    }

    public static void sendActionBar(CraftPlayer player, BaseComponent[] message) {
        send(player, new ClientboundSetActionBarTextPacket(fromBungee(message)));
    }

    public static void sendEntityEffect(CraftPlayer player, EntityEffect effect, Entity target) {
        if (player.getHandle().connection == null) {
            return;
        }
        Preconditions.checkArgument(effect.isApplicableTo(target), "Entity effect cannot apply to the target");
        send(player, new ClientboundEntityEventPacket(((CraftEntity) target).getHandle(), effect.getData()));
    }

    public static void sendSignChange(
            CraftPlayer player,
            Location location,
            List<? extends net.kyori.adventure.text.Component> lines,
            DyeColor dyeColor,
            boolean glowing
    ) {
        String[] text = new String[Math.max(4, lines == null ? 0 : lines.size())];
        if (lines != null) {
            for (int i = 0; i < lines.size(); i++) {
                text[i] = lines.get(i) == null ? "" : PaperAdventure.writeText(lines.get(i));
            }
        }
        for (int i = 0; i < text.length; i++) {
            if (text[i] == null) {
                text[i] = "";
            }
        }
        player.sendSignChange(location, text, dyeColor, glowing);
    }

    public static void sendTitle(CraftPlayer player, Title title) {
        Preconditions.checkNotNull(title, "Title is null");
        setTitleTimes(player, title.getFadeIn(), title.getStay(), title.getFadeOut());
        setSubtitle(player, title.getSubtitle() == null ? new BaseComponent[0] : title.getSubtitle());
        showTitle(player, title.getTitle());
    }

    public static void updateTitle(CraftPlayer player, Title title) {
        Preconditions.checkNotNull(title, "Title is null");
        setTitleTimes(player, title.getFadeIn(), title.getStay(), title.getFadeOut());
        if (title.getSubtitle() != null) {
            setSubtitle(player, title.getSubtitle());
        }
        showTitle(player, title.getTitle());
    }

    public static void setExperienceLevelAndProgress(CraftPlayer player, int totalExperience) {
        Preconditions.checkArgument(
            totalExperience >= 0, "Total experience points must not be negative (%s)", totalExperience);
        int level = levelForPoints(totalExperience);
        int remaining = totalExperience - pointsForLevel(level);
        ServerPlayer handle = player.getHandle();
        handle.experienceLevel = level;
        handle.experienceProgress = (float) remaining / player.getExperiencePointsNeededForNextLevel();
        handle.lastSentExp = -1;
    }

    public static void setHasSeenWinScreen(CraftPlayer player, boolean seen) {
        player.getHandle().seenCredits = seen;
    }

    public static void setPlayerListHeaderFooter(CraftPlayer player, BaseComponent header, BaseComponent footer) {
        player.setPlayerListHeaderFooter(header == null ? null : bungeeToLegacy(new BaseComponent[] {header}),
            footer == null ? null : bungeeToLegacy(new BaseComponent[] {footer}));
    }

    public static void setPlayerListHeaderFooter(CraftPlayer player, BaseComponent[] header, BaseComponent[] footer) {
        player.setPlayerListHeaderFooter(
            header == null ? null : bungeeToLegacy(header),
            footer == null ? null : bungeeToLegacy(footer));
    }

    public static void setSubtitle(CraftPlayer player, BaseComponent subtitle) {
        setSubtitle(player, new BaseComponent[] {subtitle});
    }

    public static void setSubtitle(CraftPlayer player, BaseComponent[] subtitle) {
        send(player, new ClientboundSetSubtitleTextPacket(fromBungee(subtitle)));
    }

    public static void setTitleTimes(CraftPlayer player, int fadeIn, int stay, int fadeOut) {
        send(player, new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
    }

    public static void setWardenTimeSinceLastWarning(CraftPlayer player, int time) {
        WardenSpawnTrackerBridge tracker = warden(player);
        if (tracker != null) {
            tracker.bridge$setTicksSinceLastWarning(time);
        }
    }

    public static void setWardenWarningCooldown(CraftPlayer player, int cooldown) {
        WardenSpawnTrackerBridge tracker = warden(player);
        if (tracker != null) {
            tracker.bridge$setCooldownTicks(Math.max(cooldown, 0));
        }
    }

    public static void setWardenWarningLevel(CraftPlayer player, int warningLevel) {
        player.getHandle().getWardenSpawnTracker().ifPresent(tracker -> tracker.setWarningLevel(warningLevel));
    }

    public static void showElderGuardian(CraftPlayer player, boolean silent) {
        send(player, new ClientboundGameEventPacket(
            ClientboundGameEventPacket.GUARDIAN_ELDER_EFFECT, silent ? 0F : 1F));
    }

    public static void showTitle(CraftPlayer player, BaseComponent title) {
        showTitle(player, new BaseComponent[] {title});
    }

    public static void showTitle(CraftPlayer player, BaseComponent[] title) {
        send(player, new ClientboundSetTitleTextPacket(fromBungee(title)));
    }

    public static void showTitle(
            CraftPlayer player,
            BaseComponent[] title,
            BaseComponent[] subtitle,
            int fadeIn,
            int stay,
            int fadeOut
    ) {
        setTitleTimes(player, fadeIn, stay, fadeOut);
        setSubtitle(player, subtitle);
        showTitle(player, title);
    }

    public static void showWinScreen(CraftPlayer player) {
        send(player, new ClientboundGameEventPacket(ClientboundGameEventPacket.WIN_GAME, 1));
    }

    private static void send(CraftPlayer player, net.minecraft.network.protocol.Packet<?> packet) {
        if (player.getHandle().connection != null) {
            player.getHandle().connection.send(packet);
        }
    }

    private static WardenSpawnTrackerBridge warden(CraftPlayer player) {
        return player.getHandle().getWardenSpawnTracker()
            .map(tracker -> (WardenSpawnTrackerBridge) tracker)
            .orElse(null);
    }

    private static EntityAnchorArgument.Anchor toNms(LookAnchor anchor) {
        return anchor == LookAnchor.FEET ? EntityAnchorArgument.Anchor.FEET : EntityAnchorArgument.Anchor.EYES;
    }

    private static Component fromBungee(BaseComponent[] message) {
        if (message == null || message.length == 0) {
            return Component.empty();
        }
        return CraftChatMessage.fromJSON(ComponentSerializer.toString(message));
    }

    private static String bungeeToLegacy(BaseComponent[] message) {
        return CraftChatMessage.fromComponent(fromBungee(message));
    }

    private static int pointsForLevel(int level) {
        if (level <= 16) {
            return (int) (Math.pow(level, 2) + 6 * level);
        }
        if (level <= 31) {
            return (int) (2.5 * Math.pow(level, 2) - 40.5 * level + 360.0);
        }
        return (int) (4.5 * Math.pow(level, 2) - 162.5 * level + 2220.0);
    }

    public static long getLastLogin(CraftPlayer player) {
        return ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$getLastLogin();
    }

    public static <T> T getClientOption(CraftPlayer player, com.destroystokyo.paper.ClientOption<T> option) {
        ServerPlayer handle = player.getHandle();
        if (com.destroystokyo.paper.ClientOption.SKIN_PARTS == option) {
            return option.getType().cast(new PaperSkinParts(
                handle.getEntityData().get(net.minecraft.world.entity.player.Player.DATA_PLAYER_MODE_CUSTOMISATION)
            ));
        }
        if (com.destroystokyo.paper.ClientOption.CHAT_COLORS_ENABLED == option) {
            return option.getType().cast(handle.canChatInColor());
        }
        if (com.destroystokyo.paper.ClientOption.CHAT_VISIBILITY == option) {
            return option.getType().cast(
                com.destroystokyo.paper.ClientOption.ChatVisibility.valueOf(handle.getChatVisibility().name())
            );
        }
        if (com.destroystokyo.paper.ClientOption.LOCALE == option) {
            return option.getType().cast(player.getLocale());
        }
        if (com.destroystokyo.paper.ClientOption.MAIN_HAND == option) {
            return option.getType().cast(player.getMainHand());
        }
        if (com.destroystokyo.paper.ClientOption.VIEW_DISTANCE == option) {
            return option.getType().cast(player.getClientViewDistance());
        }
        if (com.destroystokyo.paper.ClientOption.TEXT_FILTERING_ENABLED == option) {
            return option.getType().cast(handle.isTextFilteringEnabled());
        }
        if (com.destroystokyo.paper.ClientOption.ALLOW_SERVER_LISTINGS == option) {
            return option.getType().cast(handle.allowsListing());
        }
        throw new RuntimeException("Unknown settings type");
    }

    public static void sendOpLevel(CraftPlayer player, byte level) {
        Preconditions.checkArgument(level >= 0 && level <= 4, "Level must be within [0, 4]");
        ServerPlayer handle = player.getHandle();
        if (handle.connection == null) {
            return;
        }
        byte event;
        if (level <= 0) {
            event = 24;
        } else if (level >= 4) {
            event = 28;
        } else {
            event = (byte) (24 + level);
        }
        handle.connection.send(new ClientboundEntityEventPacket(handle, event));
    }

    @SuppressWarnings("unchecked")
    public static void sendMultiBlockChange(CraftPlayer player, java.util.Map<?, ?> changes) {
        ServerPlayer handle = player.getHandle();
        if (handle.connection == null || changes == null || changes.isEmpty()) {
            return;
        }
        for (java.util.Map.Entry<?, ?> entry : changes.entrySet()) {
            io.papermc.paper.math.Position position = (io.papermc.paper.math.Position) entry.getKey();
            org.bukkit.block.data.BlockData blockData = (org.bukkit.block.data.BlockData) entry.getValue();
            net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(
                position.blockX(),
                position.blockY(),
                position.blockZ()
            );
            handle.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                pos,
                ((org.bukkit.craftbukkit.v.block.data.CraftBlockData) blockData).getState()
            ));
        }
    }

    private static int levelForPoints(int points) {
        if (points <= 352) {
            return (int) Math.floor((Math.sqrt(points + 9) - 3) );
        }
        if (points <= 1507) {
            return (int) Math.floor(8.1 + Math.sqrt(0.4 * (points - 195.975)));
        }
        return (int) Math.floor(18.0556 + Math.sqrt(0.222222 * (points - 752.986)));
    }

    public static java.net.InetSocketAddress getHAProxyAddress(CraftPlayer player) {
        return null;
    }

    public static int getProtocolVersion(CraftPlayer player) {
        if (player.getHandle().connection == null) {
            return -1;
        }
        return ((io.izzel.arclight.common.bridge.core.network.ConnectionBridge)
            player.getHandle().connection.connection).bridge$getProtocolVersion();
    }

    public static java.net.InetSocketAddress getVirtualHost(CraftPlayer player) {
        if (player.getHandle().connection == null) {
            return null;
        }
        return ((io.izzel.arclight.common.bridge.core.network.ConnectionBridge)
            player.getHandle().connection.connection).bridge$getVirtualHost();
    }

    public static String getClientBrandName(CraftPlayer player) {
        if (player.getHandle().connection == null) {
            return null;
        }
        return ((io.izzel.arclight.common.bridge.core.network.ConnectionBridge)
            player.getHandle().connection.connection).bridge$getClientBrand();
    }

    public static org.bukkit.event.player.PlayerResourcePackStatusEvent.Status getResourcePackStatus(
        CraftPlayer player
    ) {
        return ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$getResourcePackStatus();
    }

    public static void setResourcePack(
        CraftPlayer player,
        java.util.UUID id,
        String url,
        byte[] hash,
        net.kyori.adventure.text.Component prompt,
        boolean force
    ) {
        Preconditions.checkArgument(id != null, "Resource pack ID cannot be null");
        Preconditions.checkArgument(url != null, "Resource pack URL cannot be null");
        ServerPlayer handle = player.getHandle();
        if (handle.connection == null) {
            return;
        }
        String hashStr = "";
        if (hash != null) {
            Preconditions.checkArgument(
                hash.length == 20, "Resource pack hash should be 20 bytes long but was %s", hash.length);
            hashStr = com.google.common.io.BaseEncoding.base16().lowerCase().encode(hash);
        }
        handle.connection.send(
            new net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket(Optional.empty()));
        handle.connection.send(new net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket(
            id,
            url,
            hashStr,
            force,
            Optional.ofNullable(prompt).map(PaperAdventure::toVanilla)
        ));
    }

    public static boolean getAffectsSpawning(CraftPlayer player) {
        return ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$getAffectsSpawning();
    }

    public static void setAffectsSpawning(CraftPlayer player, boolean affects) {
        ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$setAffectsSpawning(affects);
    }

    public static net.kyori.adventure.util.TriState hasFlyingFallDamage(CraftPlayer player) {
        return ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$getFlyingFallDamage();
    }

    public static void setFlyingFallDamage(CraftPlayer player, net.kyori.adventure.util.TriState flyingFallDamage) {
        Preconditions.checkArgument(flyingFallDamage != null, "flyingFallDamage cannot be null");
        ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$setFlyingFallDamage(flyingFallDamage);
    }

    public static boolean isListed(CraftPlayer player, org.bukkit.entity.Player other) {
        Preconditions.checkArgument(other != null, "other cannot be null");
        return !((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) player.getHandle())
            .bridge$getUnlistedPlayers()
            .contains(other.getUniqueId());
    }

    public static boolean unlistPlayer(CraftPlayer player, org.bukkit.entity.Player other) {
        Preconditions.checkNotNull(other, "hidden entity cannot be null");
        ServerPlayer handle = player.getHandle();
        if (handle.connection == null || !player.canSee(other)) {
            return false;
        }
        if (((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) handle)
            .bridge$getUnlistedPlayers()
            .add(other.getUniqueId())) {
            sendListed(player, ((CraftPlayer) other).getHandle(), false);
            return true;
        }
        return false;
    }

    public static boolean listPlayer(CraftPlayer player, org.bukkit.entity.Player other) {
        Preconditions.checkNotNull(other, "hidden entity cannot be null");
        ServerPlayer handle = player.getHandle();
        if (handle.connection == null) {
            return false;
        }
        if (!player.canSee(other)) {
            throw new IllegalStateException("Player cannot see other player");
        }
        if (((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) handle)
            .bridge$getUnlistedPlayers()
            .remove(other.getUniqueId())) {
            sendListed(player, ((CraftPlayer) other).getHandle(), true);
            return true;
        }
        return false;
    }

    public static boolean isChunkSent(CraftPlayer player, long chunkKey) {
        ServerPlayer handle = player.getHandle();
        int x = net.minecraft.world.level.ChunkPos.getX(chunkKey);
        int z = net.minecraft.world.level.ChunkPos.getZ(chunkKey);
        if (handle.connection == null) {
            return false;
        }
        return handle.serverLevel().getChunkSource().chunkMap.isChunkTracked(handle, x, z)
            && !handle.connection.chunkSender.isPending(chunkKey);
    }

    public static java.util.Set<Long> getSentChunkKeys(CraftPlayer player) {
        java.util.Set<Long> keys = new java.util.HashSet<>();
        player.getHandle().getChunkTrackingView().forEach(pos -> {
            long key = pos.toLong();
            if (isChunkSent(player, key)) {
                keys.add(key);
            }
        });
        return keys;
    }

    public static java.util.Set<org.bukkit.Chunk> getSentChunks(CraftPlayer player) {
        java.util.Set<org.bukkit.Chunk> chunks = new java.util.HashSet<>();
        for (long key : getSentChunkKeys(player)) {
            chunks.add(player.getWorld().getChunkAt(
                net.minecraft.world.level.ChunkPos.getX(key),
                net.minecraft.world.level.ChunkPos.getZ(key)
            ));
        }
        return chunks;
    }

    public static void setViewDistance(CraftPlayer player, int viewDistance) {
        ServerPlayer handle = player.getHandle();
        handle.requestedViewDistance = viewDistance;
        if (handle.connection != null) {
            int radius = handle.serverLevel().getChunkSource().chunkMap.getPlayerViewDistance(handle);
            handle.connection.send(
                new net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket(radius));
            handle.serverLevel().getChunkSource().chunkMap.updateChunkTracking(handle);
        }
    }

    public static void setPlayerProfile(
        CraftPlayer player,
        com.destroystokyo.paper.profile.PlayerProfile profile
    ) {
        Preconditions.checkArgument(profile != null, "profile cannot be null");
        ServerPlayer self = player.getHandle();
        com.mojang.authlib.GameProfile gameProfile = toGameProfile(profile);
        if (!((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) self).bridge$initialized()
            && self.connection == null) {
            ((io.izzel.arclight.common.bridge.core.world.entity.player.PlayerBridge) self)
                .bridge$setGameProfile(gameProfile);
            return;
        }
        if (self.connection == null) {
            ((io.izzel.arclight.common.bridge.core.world.entity.player.PlayerBridge) self)
                .bridge$setGameProfile(gameProfile);
            return;
        }
        for (ServerPlayer other : self.server.getPlayerList().getPlayers()) {
            CraftPlayer bukkit = ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) other)
                .bridge$getBukkitEntity();
            if (bukkit.canSee(player)) {
                hideTracked(bukkit, self);
            }
        }
        ((io.izzel.arclight.common.bridge.core.world.entity.player.PlayerBridge) self)
            .bridge$setGameProfile(gameProfile);
        for (ServerPlayer other : self.server.getPlayerList().getPlayers()) {
            CraftPlayer bukkit = ((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) other)
                .bridge$getBukkitEntity();
            if (bukkit.canSee(player)) {
                showTracked(bukkit, self);
            }
        }
        refreshPlayer(player);
    }

    private static void sendListed(CraftPlayer viewer, ServerPlayer other, boolean listed) {
        net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket packet =
            new net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket(
                net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED,
                other
            );
        packet.entries = List.of(new net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry(
            other.getUUID(),
            other.getGameProfile(),
            listed,
            other.connection.latency(),
            other.gameMode.getGameModeForPlayer(),
            other.getTabListDisplayName(),
            other.getChatSession() == null ? null : other.getChatSession().asData()
        ));
        viewer.getHandle().connection.send(packet);
    }

    private static void hideTracked(CraftPlayer viewer, ServerPlayer target) {
        if (viewer.getHandle().connection == null) {
            return;
        }
        net.minecraft.server.level.ChunkMap.TrackedEntity tracked =
            ((io.izzel.arclight.common.bridge.core.server.level.ChunkMapBridge)
                viewer.getHandle().serverLevel().getChunkSource().chunkMap)
                .bridge$trackedEntity(target.getId());
        if (tracked != null) {
            tracked.removePlayer(viewer.getHandle());
        }
        if (((io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge) target)
            .bridge$hasSentListPacket()) {
            viewer.getHandle().connection.send(
                new net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket(
                    List.of(target.getUUID())));
        }
    }

    private static void showTracked(CraftPlayer viewer, ServerPlayer target) {
        if (viewer.getHandle().connection == null) {
            return;
        }
        viewer.getHandle().connection.send(
            net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(
                List.of(target)));
        net.minecraft.server.level.ChunkMap.TrackedEntity tracked =
            ((io.izzel.arclight.common.bridge.core.server.level.ChunkMapBridge)
                viewer.getHandle().serverLevel().getChunkSource().chunkMap)
                .bridge$trackedEntity(target.getId());
        if (tracked != null) {
            tracked.updatePlayer(viewer.getHandle());
        }
    }

    private static void refreshPlayer(CraftPlayer player) {
        ServerPlayer handle = player.getHandle();
        if (handle.connection == null) {
            return;
        }
        handle.connection.send(new net.minecraft.network.protocol.game.ClientboundRespawnPacket(
            handle.createCommonSpawnInfo(handle.serverLevel()),
            net.minecraft.network.protocol.game.ClientboundRespawnPacket.KEEP_ALL_DATA
        ));
        handle.onUpdateAbilities();
        ((io.izzel.arclight.common.bridge.core.server.network.ServerGamePacketListenerImplBridge) handle.connection)
            .bridge$teleport(player.getLocation());
        handle.server.getPlayerList().sendPlayerPermissionLevel(handle);
        handle.server.getPlayerList().sendLevelInfo(handle, handle.serverLevel());
        handle.server.getPlayerList().sendAllPlayerInfo(handle);
        handle.connection.send(new net.minecraft.network.protocol.game.ClientboundSetExperiencePacket(
            handle.experienceProgress, handle.totalExperience, handle.experienceLevel));
        for (net.minecraft.world.effect.MobEffectInstance effect : handle.getActiveEffects()) {
            handle.connection.send(
                new net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket(
                    handle.getId(), effect, false));
        }
        player.updateInventory();
    }

    private static com.mojang.authlib.GameProfile toGameProfile(
        com.destroystokyo.paper.profile.PlayerProfile profile
    ) {
        com.mojang.authlib.GameProfile gameProfile =
            new com.mojang.authlib.GameProfile(profile.getId(), profile.getName());
        for (com.destroystokyo.paper.profile.ProfileProperty property : profile.getProperties()) {
            gameProfile.getProperties().put(
                property.getName(),
                new com.mojang.authlib.properties.Property(
                    property.getName(), property.getValue(), property.getSignature())
            );
        }
        return gameProfile;
    }
}
