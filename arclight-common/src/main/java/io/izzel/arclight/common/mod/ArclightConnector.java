package io.izzel.arclight.common.mod;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.util.log.ArclightI18nLogger;
import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import io.izzel.arclight.common.prts.support.PrtsStartupLog;
import io.izzel.arclight.mixin.MixinTools;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

import java.util.ArrayList;
import java.util.List;

public class ArclightConnector implements IMixinConnector {

    public static final Logger LOGGER = ArclightI18nLogger.getLogger("Arclight");

    @Override
    public void connect() {
        long startNanos = System.nanoTime();
        List<String> mixinGroups = new ArrayList<>(5);
        MixinTools.setup();
        if (ArclightCommon.api() == null || ArclightCommon.api().isModLoaded("create")) {
            Mixins.addConfiguration("mixins.arclight.railways.json");
        }
        Mixins.addConfiguration("mixins.arclight.creeper7.json");
        Mixins.addConfiguration("mixins.arclight.creeperlate.json");
        Mixins.addConfiguration("mixins.arclight.core.json");
        Mixins.addConfiguration("mixins.arclight.bukkit.json");
        mixinGroups.add("core");
        switch (ArclightPlatform.current()) {
            case VANILLA -> Mixins.addConfiguration("mixins.arclight.vanilla.json");
            case FORGE -> Mixins.addConfiguration("mixins.arclight.forge.json");
            case NEOFORGE -> {
                Mixins.addConfiguration("mixins.arclight.neoforge.json");
                Mixins.addConfiguration("prts-paper.mixins.json");
                mixinGroups.add("paper-api");
            }
        }
        LOGGER.info("mixin-load.core");
        Mixins.addConfiguration("mixins.arclight.impl.optimization.json");
        mixinGroups.add("optimization");
        LOGGER.info("mixin-load.optimization");
        // Load PRTS categories before registering their mixin configs so category switches resolve early.
        PrtsConfigManager.ensureAndLoad();
        PrtsConfigManager.upgrades().forEach((category, upgrade) ->
            LOGGER.info("[PRTS] upgraded {}", upgrade));
        PrtsConfigManager.problems().forEach((category, problem) ->
            LOGGER.warn("prts-config: {}: {}", category, problem));
        Mixins.addConfiguration("prts-fixes.mixins.json");
        Mixins.addConfiguration("prts-modsupport.mixins.json");
        mixinGroups.add("prts-fixes");
        mixinGroups.add("prts-modsupport");
        LOGGER.info("mixin-load.prts");
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        String platformLabel = switch (ArclightPlatform.current()) {
            case NEOFORGE -> "NeoForge";
            case FORGE -> "Forge";
            case FABRIC -> "Fabric";
            case VANILLA -> "Vanilla";
        };
        PrtsStartupLog.logBootstrap(platformLabel, mixinGroups, elapsedMs);
    }
}
