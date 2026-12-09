/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/** Backs GameRules.getRule(Key) with an O(1) identity map populated from this.rules so hot fluid,
 * entity, and chunk ticks avoid repeated String.equals/RegularImmutableMap hashing, while falling
 * back to this.rules.get(key) for any non-canonical equal Key instance. */
@Mixin(GameRules.class)
public abstract class PrtsGameRulesFastMixin {

    @Shadow
    @Final
    private Map<GameRules.Key<?>, GameRules.Value<?>> rules;

    @Unique
    private Reference2ObjectOpenHashMap<GameRules.Key<?>, GameRules.Value<?>> prts$fastRules;

    @Unique
    private GameRules.Value<?> prts$waterSourceRule;

    @Unique
    private GameRules.Value<?> prts$lavaSourceRule;

    @Unique
    private GameRules.Value<?> prts$mobSpawningRule;

    @Unique
    private GameRules.Value<?> prts$fireTickRule;

    @Inject(method = "<init>(Ljava/util/Map;)V", at = @At("RETURN"))
    private void prts$buildFastRulesMap(Map<GameRules.Key<?>, GameRules.Value<?>> rules, CallbackInfo ci) {
        if (this.rules != null && !this.rules.isEmpty()) {
            Reference2ObjectOpenHashMap<GameRules.Key<?>, GameRules.Value<?>> map =
                new Reference2ObjectOpenHashMap<>(this.rules);
            this.prts$fastRules = map;
            this.prts$waterSourceRule = map.get(GameRules.RULE_WATER_SOURCE_CONVERSION);
            this.prts$lavaSourceRule = map.get(GameRules.RULE_LAVA_SOURCE_CONVERSION);
            this.prts$mobSpawningRule = map.get(GameRules.RULE_DOMOBSPAWNING);
            this.prts$fireTickRule = map.get(GameRules.RULE_DOFIRETICK);
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(method = "getRule(Lnet/minecraft/world/level/GameRules$Key;)Lnet/minecraft/world/level/GameRules$Value;",
        at = @At("HEAD"), cancellable = true)
    private <T extends GameRules.Value<T>> void prts$fastGetRule(GameRules.Key<T> key,
                                                                 CallbackInfoReturnable<T> cir) {
        if (key == GameRules.RULE_WATER_SOURCE_CONVERSION && this.prts$waterSourceRule != null) {
            cir.setReturnValue((T) this.prts$waterSourceRule);
            return;
        }
        if (key == GameRules.RULE_LAVA_SOURCE_CONVERSION && this.prts$lavaSourceRule != null) {
            cir.setReturnValue((T) this.prts$lavaSourceRule);
            return;
        }
        if (key == GameRules.RULE_DOMOBSPAWNING && this.prts$mobSpawningRule != null) {
            cir.setReturnValue((T) this.prts$mobSpawningRule);
            return;
        }
        if (key == GameRules.RULE_DOFIRETICK && this.prts$fireTickRule != null) {
            cir.setReturnValue((T) this.prts$fireTickRule);
            return;
        }
        Reference2ObjectOpenHashMap<GameRules.Key<?>, GameRules.Value<?>> fast = this.prts$fastRules;
        if (fast != null) {
            GameRules.Value<?> hit = fast.get(key);
            if (hit != null) {
                cir.setReturnValue((T) hit);
            }
        }
    }
}
