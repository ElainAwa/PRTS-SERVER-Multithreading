package io.izzel.arclight.common.mixin.core.world.entity.npc;

import io.izzel.arclight.common.bridge.core.world.entity.npc.VillagerBridge;
import io.izzel.arclight.common.bridge.core.world.item.trading.MerchantOfferBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.entity.Villager;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.VillagerReplenishTradeEvent;
import org.slf4j.Logger;
import org.spigotmc.SpigotConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(net.minecraft.world.entity.npc.Villager.class)
public abstract class VillagerMixin extends AbstractVillagerMixin implements VillagerBridge {

    @Shadow
    private int numberOfRestocksToday;

    @Shadow
    private void increaseMerchantCareer() {
        throw new AssertionError();
    }

    @Override
    public void bridge$increaseMerchantCareer() {
        this.increaseMerchantCareer();
    }

    @Override
    public boolean bridge$updateTrades(int amount) {
        // 1.21.1 updateTrades always unlocks two offers; Paper addTrades needs the requested count.
        net.minecraft.world.entity.npc.Villager self = (net.minecraft.world.entity.npc.Villager) (Object) this;
        VillagerData data = self.getVillagerData();
        Int2ObjectMap<VillagerTrades.ItemListing[]> trades;
        if (self.level().enabledFeatures().contains(FeatureFlags.TRADE_REBALANCE)) {
            trades = VillagerTrades.EXPERIMENTAL_TRADES.get(data.getProfession());
            if (trades == null) {
                trades = VillagerTrades.TRADES.get(data.getProfession());
            }
        } else {
            trades = VillagerTrades.TRADES.get(data.getProfession());
        }
        if (trades == null || trades.isEmpty()) {
            return false;
        }
        VillagerTrades.ItemListing[] listings = trades.get(data.getLevel());
        if (listings == null) {
            return false;
        }
        this.addOffersFromItemListings(self.getOffers(), listings, amount);
        return true;
    }

    @Override
    public int bridge$getRestocksToday() {
        return this.numberOfRestocksToday;
    }

    @Override
    public void bridge$setRestocksToday(int restocksToday) {
        this.numberOfRestocksToday = restocksToday;
    }

    @Decorate(method = "die", at = @At(value = "INVOKE", target = "Lorg/slf4j/Logger;info(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"))
    private void arclight$logVillagerDeaths(Logger instance, String s, Object o1, Object o2) throws Throwable {
        if (!SpigotConfig.logVillagerDeaths) {
            return;
        }
        DecorationOps.callsite().invoke(instance, s, o1, o2);
    }

    @Inject(method = "rewardTradeXp", at = @At("HEAD"))
    private void arclight$tradeExperience(MerchantOffer offer, CallbackInfo ci) {
        io.izzel.arclight.common.prts.papersupport.PaperExperienceOrbSpawns.push(
            org.bukkit.entity.ExperienceOrb.SpawnReason.VILLAGER_TRADE,
            this.getTradingPlayer(),
            (net.minecraft.world.entity.npc.Villager) (Object) this);
    }

    @Inject(method = "rewardTradeXp", at = @At("RETURN"))
    private void arclight$tradeExperienceDone(MerchantOffer offer, CallbackInfo ci) {
        io.izzel.arclight.common.prts.papersupport.PaperExperienceOrbSpawns.pop();
    }

    @Inject(method = "customServerAiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/npc/Villager;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"))
    private void arclight$reason(CallbackInfo ci) {
        bridge$pushEffectCause(EntityPotionEffectEvent.Cause.VILLAGER_TRADE);
    }

    @Redirect(method = "restock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/trading/MerchantOffer;resetUses()V"))
    private void arclight$restock(MerchantOffer instance) {
        VillagerReplenishTradeEvent event = new VillagerReplenishTradeEvent((Villager) this.getBukkitEntity(), ((MerchantOfferBridge) instance).bridge$asBukkit());
        Bukkit.getPluginManager().callEvent(event);
        if (!event.isCancelled()) {
            instance.resetUses();
        }
    }

    @Redirect(method = "catchUpDemand", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/trading/MerchantOffer;resetUses()V"))
    private void arclight$replenish(MerchantOffer instance) {
        VillagerReplenishTradeEvent event = new VillagerReplenishTradeEvent((Villager) this.getBukkitEntity(), ((MerchantOfferBridge) instance).bridge$asBukkit());
        Bukkit.getPluginManager().callEvent(event);
        if (!event.isCancelled()) {
            instance.resetUses();
        }
    }

    @Inject(method = "thunderHit", cancellable = true, locals = LocalCapture.CAPTURE_FAILHARD, at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"))
    private void arclight$transformWitch(ServerLevel serverWorld, LightningBolt lightningBolt, CallbackInfo ci, Witch witchEntity) {
        if (CraftEventFactory.callEntityTransformEvent((net.minecraft.world.entity.npc.Villager) (Object) this, witchEntity, EntityTransformEvent.TransformReason.LIGHTNING).isCancelled()) {
            ci.cancel();
        } else {
            ((WorldBridge) serverWorld).bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.LIGHTNING);
            this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.TRANSFORMATION);
        }
    }

    @Inject(method = "spawnGolemIfNeeded", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/SpawnUtil;trySpawnMob(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;IIILnet/minecraft/util/SpawnUtil$Strategy;)Ljava/util/Optional;"))
    private void arclight$ironGolemReason(ServerLevel world, long p_35399_, int p_35400_, CallbackInfo ci) {
        ((WorldBridge) world).bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.VILLAGE_DEFENSE);
    }

    @Inject(method = "spawnGolemIfNeeded", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/util/SpawnUtil;trySpawnMob(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/MobSpawnType;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;IIILnet/minecraft/util/SpawnUtil$Strategy;)Ljava/util/Optional;"))
    private void arclight$ironGolemReasonReset(ServerLevel world, long p_35399_, int p_35400_, CallbackInfo ci) {
        ((WorldBridge) world).bridge$pushAddEntityReason(null);
    }
}
