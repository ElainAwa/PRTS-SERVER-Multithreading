/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Fast-paths Twilight Forest TravellersGearEvents.updateOtherModifiers for unarmored non-player
 * living entities carrying neither active Traveller's Gear attachments nor residual speed modifiers. */
@LoadIfMod(modid = "twilightforest", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "twilightforest.events.TravellersGearEvents", remap = false)
public abstract class PrtsTwilightForestTravellersFastMixin {

    @Unique
    private static volatile boolean prts$tfResolved;

    @Unique
    private static volatile AttachmentType<?> prts$slimySolesType;

    @Unique
    private static volatile AttachmentType<?> prts$travellersWingsType;

    @Unique
    private static volatile ResourceLocation prts$straightAheadId;

    @Unique
    private static volatile VarHandle prts$slimyBounceVel;

    @Unique
    private static volatile VarHandle prts$slimyHasBounced;

    @Unique
    private static volatile VarHandle prts$wingsState;

    @Unique
    private static volatile Object prts$wingsIdleState;

    @Unique
    private static final int PRTS$MAX_TRACKED_BOOTED_IDS = 4096;

    @Unique
    private static final AtomicBoolean prts$anyNonPlayerWoreBoots = new AtomicBoolean();

    @Unique
    private static final AtomicBoolean prts$bootedTrackerOverflow = new AtomicBoolean();

    @Unique
    private static final Set<Integer> prts$bootedNonPlayerIds = ConcurrentHashMap.newKeySet();

    @Unique
    private static boolean prts$ensureResolved(ClassLoader loader) {
        if (prts$tfResolved) {
            return prts$slimySolesType != null && prts$travellersWingsType != null && prts$straightAheadId != null;
        }
        try {
            Class<?> attCls = Class.forName("twilightforest.init.TFDataAttachments", false, loader);
            Field slimyField = attCls.getField("SLIMY_SOLES_BOUNCE_INFO");
            Field wingsField = attCls.getField("TRAVELLERS_WINGS");
            Object slimyHolder = slimyField.get(null);
            Object wingsHolder = wingsField.get(null);
            AttachmentType<?> slimy = slimyHolder instanceof Supplier<?> s && s.get() instanceof AttachmentType<?> t
                ? t : null;
            AttachmentType<?> wings = wingsHolder instanceof Supplier<?> s && s.get() instanceof AttachmentType<?> t
                ? t : null;
            Class<?> modCls = Class.forName("twilightforest.init.TFAttributeModifiers", false, loader);
            Field speedField = modCls.getField("STRAIGHT_AHEAD_ATTRIBUTE_MODIFIER_LOCATION");
            ResourceLocation speedId = speedField.get(null) instanceof ResourceLocation rl ? rl : null;
            Class<?> slimyDataCls = Class.forName("twilightforest.components.entity.SlimySolesAttachment", false, loader);
            Class<?> wingsDataCls = Class.forName("twilightforest.components.entity.TravellersWingsAttachment", false, loader);
            Class<?> wingStateCls = Class.forName("twilightforest.components.entity.TravellersWingsAttachment$WingState", false, loader);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            VarHandle velVh = lookup.unreflectVarHandle(slimyDataCls.getField("bounceVelocity"));
            VarHandle bouncedVh = lookup.unreflectVarHandle(slimyDataCls.getField("hasBounced"));
            VarHandle stateVh = lookup.unreflectVarHandle(wingsDataCls.getField("state"));
            Object idleConst = wingStateCls.getField("IDLE").get(null);
            if (slimy != null && wings != null && speedId != null
                && velVh != null && bouncedVh != null && stateVh != null && idleConst != null) {
                prts$slimyBounceVel = velVh;
                prts$slimyHasBounced = bouncedVh;
                prts$wingsState = stateVh;
                prts$wingsIdleState = idleConst;
                prts$slimySolesType = slimy;
                prts$travellersWingsType = wings;
                prts$straightAheadId = speedId;
            }
        } catch (Throwable ignored) {
        } finally {
            prts$tfResolved = true;
        }
        return prts$slimySolesType != null && prts$travellersWingsType != null && prts$straightAheadId != null;
    }

    @Inject(
        method = "updateOtherModifiers(Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Post;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private void prts$skipUnarmoredNonPlayerLiving(EntityTickEvent.Post event, CallbackInfo ci) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity living)) {
            ci.cancel();
            return;
        }
        if (living instanceof Player) {
            return;
        }
        if (!living.isAlive() || living.isRemoved()) {
            prts$bootedNonPlayerIds.remove(living.getId());
            ci.cancel();
            return;
        }
        if (!living.getItemBySlot(EquipmentSlot.FEET).isEmpty()) {
            prts$anyNonPlayerWoreBoots.set(true);
            if (!prts$bootedTrackerOverflow.get()) {
                if (prts$bootedNonPlayerIds.size() < PRTS$MAX_TRACKED_BOOTED_IDS) {
                    prts$bootedNonPlayerIds.add(living.getId());
                } else {
                    prts$bootedTrackerOverflow.set(true);
                    prts$bootedNonPlayerIds.clear();
                }
            }
            return;
        }
        if (!living.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
            || !living.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
            || !living.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
            return;
        }
        if (!prts$ensureResolved(this.getClass().getClassLoader())) {
            return;
        }
        if (living.hasAttachments()) {
            if (living.hasData(prts$slimySolesType)) {
                Object slimy = living.getData(prts$slimySolesType);
                if (slimy != null) {
                    double vel = (double) prts$slimyBounceVel.get(slimy);
                    boolean bounced = (boolean) prts$slimyHasBounced.get(slimy);
                    if (vel != 0.0D && !bounced) {
                        return;
                    }
                }
            }
            if (living.hasData(prts$travellersWingsType)) {
                Object wings = living.getData(prts$travellersWingsType);
                if (wings != null && prts$wingsState.get(wings) != prts$wingsIdleState) {
                    return;
                }
            }
        }
        // STRAIGHT_AHEAD is applied via addOrUpdateTransientModifier (non-persistent), so a
        // non-player living entity that never wore boots in this session cannot hold it.
        if (!prts$anyNonPlayerWoreBoots.get()
                || (!prts$bootedTrackerOverflow.get() && !prts$bootedNonPlayerIds.contains(living.getId()))) {
            ci.cancel();
            return;
        }
        AttributeInstance speed = living.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.hasModifier(prts$straightAheadId)) {
            return;
        }
        prts$bootedNonPlayerIds.remove(living.getId());
        ci.cancel();
    }
}
