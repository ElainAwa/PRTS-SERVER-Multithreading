/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Upgrades Hundred Years War RelationSystem global tables to concurrent maps so parallel vanilla
 * mob target scans and hurt hooks never CME against RelationSystem mutations or cleanups. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.utils.RelationSystem", remap = false)
public abstract class PrtsHywRelationSystemConcurrentMixin {

    @Shadow(remap = false) @Mutable @Final private static Map<Object, Integer> npcPoints;
    @Shadow(remap = false) @Mutable @Final private static Set<String> campaignRewardReceipts;
    @Shadow(remap = false) @Mutable @Final private static Map<UUID, Object> nations;
    @Shadow(remap = false) private static Map<UUID, Map<UUID, Object>> Relations;
    @Shadow(remap = false) private static Map<UUID, Object> RelationDataMap;
    @Shadow(remap = false) @Mutable @Final private static Map<UUID, Object> TeamDataMap;
    @Shadow(remap = false) @Mutable @Final private static Map<UUID, Map<UUID, Object>> damageRecords;
    @Shadow(remap = false) @Mutable @Final private static Map<UUID, Map<UUID, Long>> hostileToNeutralSwitchTime;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$initConcurrentTables(CallbackInfo ci) {
        prts$upgradeAllTables();
    }

    @Inject(method = "loadRelations(Ljava/nio/file/Path;)V", at = @At("RETURN"), remap = false)
    private static void prts$reupgradeAfterLoad(Path path, CallbackInfo ci) {
        prts$upgradeAllTables();
    }

    @Unique
    private static void prts$upgradeAllTables() {
        if (!(npcPoints instanceof ConcurrentHashMap)) {
            npcPoints = npcPoints == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(npcPoints);
        }
        if (!(campaignRewardReceipts instanceof ConcurrentHashMap.KeySetView<?, ?>)) {
            Set<String> next = ConcurrentHashMap.newKeySet();
            if (campaignRewardReceipts != null) {
                next.addAll(campaignRewardReceipts);
            }
            campaignRewardReceipts = next;
        }
        if (!(nations instanceof ConcurrentHashMap)) {
            nations = nations == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(nations);
        }
        Relations = PrtsModConcurrency.newConcurrentNestedMap(Relations);
        if (!(RelationDataMap instanceof ConcurrentHashMap)) {
            RelationDataMap = RelationDataMap == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(RelationDataMap);
        }
        if (!(TeamDataMap instanceof ConcurrentHashMap)) {
            TeamDataMap = TeamDataMap == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(TeamDataMap);
        }
        damageRecords = PrtsModConcurrency.newConcurrentNestedMap(damageRecords);
        hostileToNeutralSwitchTime = PrtsModConcurrency.newConcurrentNestedMap(hostileToNeutralSwitchTime);
    }
}
