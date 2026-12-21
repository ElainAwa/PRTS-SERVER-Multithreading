/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.entity.villager.Reputation;
import com.destroystokyo.paper.entity.villager.ReputationType;
import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.ai.gossip.GossipContainerBridge;
import io.izzel.arclight.common.bridge.core.world.entity.npc.VillagerBridge;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.entity.ai.gossip.GossipType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerTrades;
import org.bukkit.craftbukkit.v.entity.CraftVillager;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class PaperVillagers {

    private PaperVillagers() {
    }

    public static boolean addTrades(CraftVillager villager, int amount) {
        Preconditions.checkArgument(amount > 0, "Number of trades unlocked must be positive");
        return ((VillagerBridge) villager.getHandle()).bridge$updateTrades(amount);
    }

    public static void clearReputations(CraftVillager villager) {
        gossip(villager).bridge$clearGossips();
    }

    public static Reputation getReputation(CraftVillager villager, UUID uniqueId) {
        Map<GossipType, Integer> values = gossip(villager).bridge$getGossipEntries().get(uniqueId);
        return toReputation(values);
    }

    public static Map<UUID, Reputation> getReputations(CraftVillager villager) {
        Map<UUID, Reputation> reputations = new LinkedHashMap<>();
        gossip(villager).bridge$getGossipEntries()
            .forEach((uuid, values) -> reputations.put(uuid, toReputation(values)));
        return reputations;
    }

    public static int getRestocksToday(CraftVillager villager) {
        return ((VillagerBridge) villager.getHandle()).bridge$getRestocksToday();
    }

    public static boolean increaseLevel(CraftVillager villager, int amount) {
        Preconditions.checkArgument(amount > 0, "Level earned must be positive");
        int supposedFinalLevel = villager.getVillagerLevel() + amount;
        Preconditions.checkArgument(
            VillagerData.MIN_VILLAGER_LEVEL <= supposedFinalLevel
                && supposedFinalLevel <= VillagerData.MAX_VILLAGER_LEVEL,
            "Final level reached after the donation (%s) must be between [%s, %s]",
            supposedFinalLevel,
            VillagerData.MIN_VILLAGER_LEVEL,
            VillagerData.MAX_VILLAGER_LEVEL
        );
        Villager handle = villager.getHandle();
        Int2ObjectMap<VillagerTrades.ItemListing[]> trades =
            VillagerTrades.TRADES.get(handle.getVillagerData().getProfession());
        if (trades == null || trades.isEmpty()) {
            handle.setVillagerData(handle.getVillagerData().setLevel(supposedFinalLevel));
            return false;
        }
        VillagerBridge bridge = (VillagerBridge) handle;
        while (amount > 0) {
            bridge.bridge$increaseMerchantCareer();
            amount--;
        }
        return true;
    }

    public static void setReputation(CraftVillager villager, UUID uniqueId, Reputation reputation) {
        GossipContainerBridge gossip = gossip(villager);
        gossip.bridge$ensureGossip(uniqueId);
        for (ReputationType type : ReputationType.values()) {
            if (reputation.hasReputationSet(type)) {
                gossip.bridge$setGossip(uniqueId, gossipType(type), reputation.getReputation(type));
            }
        }
    }

    public static void setReputations(CraftVillager villager, Map<UUID, Reputation> reputations) {
        reputations.forEach((uuid, reputation) -> setReputation(villager, uuid, reputation));
    }

    public static void setRestocksToday(CraftVillager villager, int restocksToday) {
        ((VillagerBridge) villager.getHandle()).bridge$setRestocksToday(restocksToday);
    }

    private static GossipContainerBridge gossip(CraftVillager villager) {
        return (GossipContainerBridge) villager.getHandle().getGossips();
    }

    private static Reputation toReputation(Map<GossipType, Integer> values) {
        Map<ReputationType, Integer> mapped = new EnumMap<>(ReputationType.class);
        if (values != null) {
            values.forEach((type, value) -> mapped.put(reputationType(type), value));
        }
        return new Reputation(mapped);
    }

    private static ReputationType reputationType(GossipType type) {
        return ReputationType.valueOf(type.name());
    }

    private static GossipType gossipType(ReputationType type) {
        return GossipType.valueOf(type.name());
    }
}
