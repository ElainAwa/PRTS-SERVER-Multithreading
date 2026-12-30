package io.izzel.arclight.common.mixin.core.world.entity;

import io.izzel.arclight.common.bridge.core.world.entity.ExperienceOrbBridge;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerPickupConservation;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerPickupWiring;
import io.izzel.arclight.common.prts.papersupport.PaperExperienceOrbSpawns;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import io.izzel.arclight.mixin.Local;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.level.Level;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.entity.ExperienceOrb.SpawnReason;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerExpCooldownChangeEvent;
import org.objectweb.asm.Opcodes;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.UUID;

@Mixin(ExperienceOrb.class)
public abstract class ExperienceOrbMixin extends EntityMixin implements ExperienceOrbBridge {

    // @formatter:off
    @Shadow private Player followingPlayer;
    @Shadow public abstract boolean hurt(DamageSource source, float amount);
    @Shadow public int value;
    @Shadow private int count;
    // @formatter:on

    @Override
    public int bridge$getCount() {
        return this.count;
    }

    @Override
    public void bridge$setCount(int count) {
        this.count = count;
    }

    @Unique
    private UUID arclight$sourceEntityId;

    @Unique
    private UUID arclight$triggerEntityId;

    @Unique
    private SpawnReason arclight$spawnReason = SpawnReason.UNKNOWN;

    @Override
    public UUID bridge$getSourceEntityId() {
        return this.arclight$sourceEntityId;
    }

    @Override
    public void bridge$setSourceEntityId(UUID sourceEntityId) {
        this.arclight$sourceEntityId = sourceEntityId;
    }

    @Override
    public UUID bridge$getTriggerEntityId() {
        return this.arclight$triggerEntityId;
    }

    @Override
    public void bridge$setTriggerEntityId(UUID triggerEntityId) {
        this.arclight$triggerEntityId = triggerEntityId;
    }

    @Override
    public SpawnReason bridge$getSpawnReason() {
        return this.arclight$spawnReason;
    }

    @Override
    public void bridge$setSpawnReason(SpawnReason spawnReason) {
        this.arclight$spawnReason = spawnReason == null ? SpawnReason.UNKNOWN : spawnReason;
    }

    @Inject(
        method = "<init>(Lnet/minecraft/world/level/Level;DDDI)V",
        at = @At("RETURN")
    )
    private void arclight$applySpawn(Level level, double x, double y, double z, int value, CallbackInfo ci) {
        PaperExperienceOrbSpawns.apply((ExperienceOrb) (Object) this);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("RETURN"))
    private void arclight$writeSpawn(CompoundTag compound, CallbackInfo ci) {
        CompoundTag data = new CompoundTag();
        if (this.arclight$sourceEntityId != null) {
            data.putUUID("source", this.arclight$sourceEntityId);
        }
        if (this.arclight$triggerEntityId != null) {
            data.putUUID("trigger", this.arclight$triggerEntityId);
        }
        if (this.arclight$spawnReason != null && this.arclight$spawnReason != SpawnReason.UNKNOWN) {
            data.putString("reason", this.arclight$spawnReason.name());
        }
        compound.put("Paper.ExpData", data);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("RETURN"))
    private void arclight$readSpawn(CompoundTag compound, CallbackInfo ci) {
        if (!compound.contains("Paper.ExpData", CompoundTag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag data = compound.getCompound("Paper.ExpData");
        if (data.hasUUID("source")) {
            this.arclight$sourceEntityId = data.getUUID("source");
        }
        if (data.hasUUID("trigger")) {
            this.arclight$triggerEntityId = data.getUUID("trigger");
        }
        if (data.contains("reason")) {
            try {
                this.arclight$spawnReason = SpawnReason.valueOf(data.getString("reason"));
            } catch (IllegalArgumentException ignored) {
                this.arclight$spawnReason = SpawnReason.UNKNOWN;
            }
        }
    }

    private transient Player arclight$lastPlayer;

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"))
    private void arclight$tickDespawn(CallbackInfo ci) {
        this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.DESPAWN);
    }

    @Inject(method = "merge", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"))
    private void arclight$merge(CallbackInfo ci) {
        this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.MERGE);
    }

    @Inject(method = "playerTouch", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"))
    private void arclight$pickup(CallbackInfo ci) {
        this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.PICKUP);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private void arclight$captureLast(CallbackInfo ci) {
        arclight$lastPlayer = this.followingPlayer;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void arclight$captureReset(CallbackInfo ci) {
        arclight$lastPlayer = null;
    }

    @WrapOperation(method = "tick", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 4, target = "Lnet/minecraft/world/entity/ExperienceOrb;followingPlayer:Lnet/minecraft/world/entity/player/Player;"))
    private Player arclight$targetPlayer(ExperienceOrb entity, Operation<Player> original) {
        if (this.followingPlayer != arclight$lastPlayer) {
            EntityTargetLivingEntityEvent event = CraftEventFactory.callEntityTargetLivingEvent((ExperienceOrb) (Object) this, this.followingPlayer, (this.followingPlayer != null) ? EntityTargetEvent.TargetReason.CLOSEST_PLAYER : EntityTargetEvent.TargetReason.FORGOT_TARGET);
            LivingEntity target = (event.getTarget() == null) ? null : ((CraftLivingEntity) event.getTarget()).getHandle();

            if (event.isCancelled()) {
                this.followingPlayer = arclight$lastPlayer;
                return null;
            } else {
                this.followingPlayer = (target instanceof Player) ? (Player) target : null;
            }
        }
        return this.followingPlayer;
    }

    @Decorate(method = "playerTouch", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;giveExperiencePoints(I)V"))
    private void arclight$expChange(Player player, int amount) throws Throwable {
        int granted = CraftEventFactory.callPlayerExpChangeEvent(player, amount).getAmount();
        // PRTS experience admission: the same session/duplicate rule; vanilla grants the XP once.
        if (KernelSettings.enabled()) {
            String playerKey = player.getUUID().toString();
            long generation = PlayerPickupWiring.generation(playerKey);
            PlayerPickupWiring.Admission admission = PlayerPickupWiring.admit(playerKey,
                generation, PlayerPickupConservation.Kind.EXPERIENCE,
                ((ExperienceOrb) (Object) this).getUUID() + ":xp:" + granted, Math.max(1, granted), true);
            if (admission != PlayerPickupWiring.Admission.COMMITTED
                && admission != PlayerPickupWiring.Admission.DISABLED) {
                DecorationOps.cancel().invoke();
                return;
            }
        }
        DecorationOps.callsite().invoke(player, granted);
    }

    @Decorate(method = "playerTouch", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, target = "Lnet/minecraft/world/entity/player/Player;takeXpDelay:I"))
    private void arclight$cooldown(Player instance, int value) throws Throwable {
        DecorationOps.callsite().invoke(instance, CraftEventFactory.callPlayerXpCooldownEvent(instance, value, PlayerExpCooldownChangeEvent.ChangeReason.PICKUP_ORB).getNewCooldown());
    }

    @Decorate(method = "repairPlayerItems", inject = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;setDamageValue(I)V"))
    private void arclight$itemMend(ServerPlayer serverPlayer, int i, @Local(ordinal = -1) ItemStack itemstack,
                                   @Local(ordinal = -1) Optional<EnchantedItemInUse> optional, @Local(ordinal = -1) int k) throws Throwable {
        org.bukkit.event.player.PlayerItemMendEvent event = CraftEventFactory.callPlayerItemMendEvent(serverPlayer, (ExperienceOrb) (Object) this, itemstack, optional.get().inSlot(), k);
        k = event.getRepairAmount();
        if (event.isCancelled()) {
            DecorationOps.cancel().invoke(i);
            return;
        }
        DecorationOps.blackhole().invoke(k);
    }

    @Decorate(method = "repairPlayerItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ExperienceOrb;repairPlayerItems(Lnet/minecraft/server/level/ServerPlayer;I)I"))
    private int arclight$updateXp(ExperienceOrb instance, ServerPlayer serverPlayer, int i) throws Throwable {
        this.value = i;
        return (int) DecorationOps.callsite().invoke(instance, serverPlayer, i);
    }

    @Inject(method = "getExperienceValue", cancellable = true, at = @At("HEAD"))
    private static void arclight$higherLevelSplit(int expValue, CallbackInfoReturnable<Integer> cir) {
        // @formatter:off
        if (expValue > 162670129) { cir.setReturnValue(expValue - 100000); return; }
        if (expValue > 81335063) { cir.setReturnValue(81335063); return; }
        if (expValue > 40667527) { cir.setReturnValue(40667527); return; }
        if (expValue > 20333759) { cir.setReturnValue(20333759); return; }
        if (expValue > 10166857) { cir.setReturnValue(10166857); return; }
        if (expValue > 5083423) { cir.setReturnValue(5083423); return; }
        if (expValue > 2541701) { cir.setReturnValue(2541701); return; }
        if (expValue > 1270849) { cir.setReturnValue(1270849); return; }
        if (expValue > 635413) { cir.setReturnValue(635413); return; }
        if (expValue > 317701) { cir.setReturnValue(317701); return; }
        if (expValue > 158849) { cir.setReturnValue(158849); return; }
        if (expValue > 79423) { cir.setReturnValue(79423); return; }
        if (expValue > 39709) { cir.setReturnValue(39709); return; }
        if (expValue > 19853) { cir.setReturnValue(19853); return; }
        if (expValue > 9923) { cir.setReturnValue(9923); return; }
        if (expValue > 4957) { cir.setReturnValue(4957); }
        // @formatter:on
    }
}
