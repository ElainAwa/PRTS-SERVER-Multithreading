/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import com.google.common.collect.MapMaker;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Declarative rule registry and MethodHandle extractor backing tier B (rule-driven L1.5 topology
 * extraction for Create/AE2/MineColonies/Mekanism/RS and their addons) and tier A (zero-adapter
 * spatial auto-partitioning for stateless-static local mod machines). */
public final class ModTopologyRuleRegistry {

    /** Declarative rule mapping a base class or package prefix to a topology key, optional local
     * fallback topology, and footprint halo. */
    public record Rule(String ruleId, String baseClassName, String packagePrefix,
                       String[] accessorChain, String keyPrefix, int footprintRadius,
                       boolean crossDimension, String fixedKey, ModDomain.Tier tier,
                       String[] fallbackAccessorChain, String fallbackKeyPrefix) {
        public Rule(String ruleId, String baseClassName, String packagePrefix,
                    String[] accessorChain, String keyPrefix, int footprintRadius,
                    boolean crossDimension, String fixedKey, ModDomain.Tier tier) {
            this(ruleId, baseClassName, packagePrefix, accessorChain, keyPrefix,
                footprintRadius, crossDimension, fixedKey, tier, new String[0], "");
        }
    }

    /** Resolved scheduling assignment for one live mod object (BlockEntity, Entity, or hub unit). */
    public record Resolution(ModDomain.Tier tier, String modId, String laneGroupId,
                             String circuitKey, String topologyKey, String processMutexKey,
                             int footprintRadius, boolean crossDimension) {
        public Resolution(ModDomain.Tier tier, String modId, String laneGroupId,
                          String topologyKey, String processMutexKey,
                          int footprintRadius, boolean crossDimension) {
            this(tier, modId, laneGroupId, laneGroupId, topologyKey, processMutexKey,
                footprintRadius, crossDimension);
        }
    }

    private static final class CompiledAccessor {
        final String step;
        final MethodHandle handle;

        CompiledAccessor(String step, MethodHandle handle) {
            this.step = step;
            this.handle = handle;
        }
    }

    private static final class CompiledBinding {
        final Rule rule;
        final String modId;
        final String classCircuitKey;
        final boolean spatialAuto;
        final boolean unsafeHost;
        final CompiledAccessor[] chain;
        final CompiledAccessor[] fallbackChain;

        CompiledBinding(Rule rule, String modId, String classCircuitKey,
                        boolean spatialAuto, boolean unsafeHost, CompiledAccessor[] chain,
                        CompiledAccessor[] fallbackChain) {
            this.rule = rule;
            this.modId = modId;
            this.classCircuitKey = classCircuitKey;
            this.spatialAuto = spatialAuto;
            this.unsafeHost = unsafeHost;
            this.chain = chain;
            this.fallbackChain = fallbackChain;
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ModTopologyRuleRegistry.class);
    // Mutated only during initialization or under the registry lock. Readers use immutable bindings.
    private static final List<Rule> RULES = new ArrayList<>();
    private static final Set<String> SPATIAL_AUTO_PREFIXES = ConcurrentHashMap.newKeySet();
    private static List<Rule> configuredRules = List.of();
    private static int configuredRuleOffset;
    private static Set<String> configuredPrefixes = Set.of();
    private static Set<String> configuredPins = Set.of();
    private static volatile Bindings bindings;
    private static final AtomicLong IDENTITY_SEQ = new AtomicLong(1L);
    // Guava weak keys use identity, so lookup never calls mod-defined equality on mutable networks.
    private static final ConcurrentMap<Object, Long> OBJECT_IDS = new MapMaker().weakKeys().makeMap();
    private static final AtomicInteger VERSION = new AtomicInteger(1);
    private static volatile int builtInRuleCount;
    private static volatile int customRuleCount;
    private static volatile int customPinnedL0Count;
    private static volatile boolean customYamlLoaded;
    private static Path loadedPath;

    /** Read-only startup summary of built-in and operator-supplied topology rules. */
    public record StartupSummary(int builtInRules, int customRules, boolean customYamlLoaded, int pinnedL0Mods) {
    }

    // Each generation owns its ClassValue. A racing old computation cannot fill the new cache.
    private static final class Bindings extends ClassValue<CompiledBinding> {
        final List<Rule> rules;
        final Set<String> prefixes;
        final Set<String> pins;

        Bindings() {
            List<Rule> merged = new ArrayList<>(RULES);
            merged.addAll(configuredRuleOffset, configuredRules);
            rules = List.copyOf(merged);
            Set<String> allPrefixes = new java.util.HashSet<>(configuredPrefixes);
            allPrefixes.addAll(SPATIAL_AUTO_PREFIXES);
            prefixes = Set.copyOf(allPrefixes);
            pins = configuredPins;
        }

        @Override
        protected CompiledBinding computeValue(Class<?> type) {
            return compileBinding(type, this);
        }
    }

    private static void publishBindings() {
        bindings = new Bindings();
        VERSION.incrementAndGet();
    }

    public static final Path DEFAULT_TOPOLOGY_YAML = Paths.get("prts-config", "mod-topology.yml");

    static {
        registerBuiltInRules();
        builtInRuleCount = RULES.size();
        bindings = new Bindings();
        reloadFromYaml(DEFAULT_TOPOLOGY_YAML);
        KernelModule.registerPolicyRefreshHook(() -> reloadFromYaml(DEFAULT_TOPOLOGY_YAML));
    }

    /** Returns a startup-safe summary of built-in and custom topology rules. */
    public static synchronized StartupSummary startupSummary() {
        return new StartupSummary(builtInRuleCount, customRuleCount, customYamlLoaded, customPinnedL0Count);
    }

    /** Loads optional operator-supplied topology rules, safe shared libraries, spatial-auto prefixes,
     * and hard L0 mod/package pins from {@code yamlPath} when present; never creates or modifies files. */
    public static synchronized void reloadFromYaml(Path yamlPath) {
        if (yamlPath == null || !Files.isRegularFile(yamlPath)) {
            if (yamlPath != null && yamlPath.equals(loadedPath) && Files.notExists(yamlPath)) {
                clearConfiguration();
                publishBindings();
            }
            return;
        }
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(yamlPath.toFile());
            List<Rule> parsed = new ArrayList<>();
            List<String> pinnedMods = new ArrayList<>();
            Set<String> prefixes = new java.util.HashSet<>();
            int loadedPins = 0;
            for (String prefix : yaml.getStringList("spatial-auto-prefixes")) {
                if (prefix != null && !prefix.isBlank()) {
                    prefixes.add(prefix.trim());
                }
            }
            for (String pinned : yaml.getStringList("l0-pinned-mods")) {
                if (pinned == null || pinned.isBlank()) {
                    LOGGER.warn("[PRTS-modcompat] Ignoring blank entry in l0-pinned-mods ({})", yamlPath);
                    continue;
                }
                pinnedMods.add(pinned);
                loadedPins++;
            }
            Set<String> reloadedPackages = new java.util.LinkedHashSet<>();
            for (String pkg : yaml.getStringList("l0-pinned-packages")) {
                String normalized = normalizePackagePrefix(pkg);
                if (normalized == null) {
                    LOGGER.warn("[PRTS-modcompat] Ignoring blank entry in l0-pinned-packages ({})", yamlPath);
                    continue;
                }
                reloadedPackages.add(normalized);
                loadedPins++;
            }
            ConfigurationSection rulesSec = yaml.getConfigurationSection("rules");
            if (rulesSec != null) {
                for (String ruleId : rulesSec.getKeys(false)) {
                    ConfigurationSection rs = rulesSec.getConfigurationSection(ruleId);
                    if (rs == null) {
                        LOGGER.warn("[PRTS-modcompat] Skipping malformed rule '{}' in {}: expected YAML mapping",
                            ruleId, yamlPath);
                        continue;
                    }
                    String baseClass = rs.getString("base-class", "").trim();
                    String pkgPrefix = rs.getString("package-prefix", "").trim();
                    if (baseClass.isEmpty() && pkgPrefix.isEmpty()) {
                        LOGGER.warn("[PRTS-modcompat] Skipping rule '{}' in {}: both base-class and package-prefix are empty",
                            ruleId, yamlPath);
                        continue;
                    }
                    List<String> chainList = rs.getStringList("accessor-chain");
                    String keyPrefix = rs.getString("key-prefix", ruleId);
                    int radius = Math.max(0, Math.min(2, rs.getInt("footprint-radius", 1)));
                    boolean crossDim = rs.getBoolean("cross-dimension", false);
                    String fixedKey = rs.getString("fixed-key", "");
                    ModDomain.Tier tier = parseTier(rs.getString("tier", "L1_5_TOPOLOGY"), ruleId, yamlPath);
                    parsed.add(new Rule(ruleId, baseClass, pkgPrefix,
                        chainList.toArray(new String[0]), keyPrefix, radius, crossDim, fixedKey, tier));
                }
            }
            // Preserve last-declared priority without accumulating duplicate rules on refresh.
            java.util.Collections.reverse(parsed);
            List<String> libraries = yaml.getStringList("safe-shared-libraries");
            List<String> plugins = yaml.getStringList("admitted-plugins");
            for (String pinned : pinnedMods) {
                ModCircuitBreaker.pinToMainThread(pinned);
            }
            configuredRules = List.copyOf(parsed);
            configuredRuleOffset = 0;
            configuredPrefixes = Set.copyOf(prefixes);
            configuredPins = Set.copyOf(reloadedPackages);
            ModIdentityResolver.replaceConfiguredLibraries(libraries);
            ModEventAndPluginRouter.replaceConfiguredPlugins(plugins);
            loadedPath = yamlPath;
            customYamlLoaded = true;
            customRuleCount = parsed.size();
            customPinnedL0Count = loadedPins;
            publishBindings();
        } catch (Throwable t) {
            LOGGER.warn("[PRTS-modcompat] Failed to load topology YAML {}: {}", yamlPath, t.getMessage());
        }
    }

    private static void clearConfiguration() {
        configuredRules = List.of();
        configuredRuleOffset = 0;
        configuredPrefixes = Set.of();
        configuredPins = Set.of();
        ModIdentityResolver.replaceConfiguredLibraries(List.of());
        ModEventAndPluginRouter.replaceConfiguredPlugins(List.of());
        loadedPath = null;
        customYamlLoaded = false;
        customRuleCount = 0;
        customPinnedL0Count = 0;
    }

    private static ModDomain.Tier parseTier(String raw, String ruleId, Path yamlPath) {
        if (raw == null || raw.isBlank()) {
            return ModDomain.Tier.L1_5_TOPOLOGY;
        }
        try {
            return ModDomain.Tier.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            LOGGER.warn("[PRTS-modcompat] Invalid tier '{}' for rule '{}' in {}; falling back to L1_5_TOPOLOGY",
                raw, ruleId, yamlPath);
            return ModDomain.Tier.L1_5_TOPOLOGY;
        }
    }

    private static String normalizePackagePrefix(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Returns true when {@code className} falls under any operator-configured L0 package pin. */
    public static boolean isPinnedL0Package(String className) {
        return isPinnedL0Package(className, bindings.pins);
    }

    private static boolean isPinnedL0Package(String className, Set<String> pins) {
        if (className == null || className.isEmpty() || pins.isEmpty()) {
            return false;
        }
        for (String prefix : pins) {
            if (className.equals(prefix)
                    || (className.startsWith(prefix) && className.length() > prefix.length()
                        && className.charAt(prefix.length()) == '.')) {
                return true;
            }
        }
        return false;
    }

    private ModTopologyRuleRegistry() {
    }

    public static final String CREATE_KINETIC_SHARD_PROPERTY = "arclight.prts.createKineticShard";
    public static final String MINECOLONIES_CITIZEN_SHARD_PROPERTY = "arclight.prts.minecoloniesCitizenShard";

    private static boolean createKineticShardingEnabled() {
        String raw = System.getProperty(CREATE_KINETIC_SHARD_PROPERTY);
        return raw == null || !raw.equalsIgnoreCase("false");
    }

    private static boolean minecoloniesCitizenShardingEnabled() {
        String raw = System.getProperty(MINECOLONIES_CITIZEN_SHARD_PROPERTY);
        return raw == null || !raw.equalsIgnoreCase("false");
    }

    private static void registerBuiltInRules() {
        // Encased fans run kinetic tick, AirCurrent.rebuild(), and local handler processing on workers;
        // entity pushing/processing defers to the host only when caughtEntities is non-empty.
        RULES.add(new Rule(
            "create-encased-fan", "com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity", "",
            new String[0], "create:encased_fan", 2, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create's own bearing package (Mechanical, Windmill, Clockwork) defers rare assemble/disassemble
        // transitions to the host and runs steady-state rotation ticks safely in L1_5_TOPOLOGY.
        // Scoped by package prefix so addon subclasses (e.g. create_rns MinerBearing) keep their own lane.
        RULES.add(new Rule(
            "create-bearing", "", "com.simibubi.create.content.contraptions.bearing.",
            createKineticShardingEnabled() ? new String[0] : new String[]{"network"},
            "create:kinetic", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create: Rock & Stone deposit miners (including MinerBearingBlockEntity, which implements
        // IControlContraption/IDisplayAssemblyExceptions) defer assembly transitions to the host and
        // execute steady-state ticks on one dedicated L1 lane; must precede contraption L0 rules.
        RULES.add(new Rule(
            "create-rns-deposit", "", "com.bmaster.createrns.content.deposit.",
            new String[0], "create_rns:deposit", 1, false, "create_rns:deposit", ModDomain.Tier.L1_LANE));
        // Create contraption controllers, assemblers, train stations, and contraption entities
        // mutate multi-chunk blocks and spawn/discard structural entities; pin to host thread.
        RULES.add(new Rule(
            "create-contraption-controller", "com.simibubi.create.content.contraptions.IControlContraption", "",
            new String[0], "create:contraption_controller", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "create-contraption-assembler", "com.simibubi.create.content.contraptions.IDisplayAssemblyExceptions", "",
            new String[0], "create:contraption_assembler", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "create-train-station", "com.simibubi.create.content.trains.station.StationBlockEntity", "",
            new String[0], "create:train_station", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "create-contraption", "com.simibubi.create.content.contraptions.AbstractContraptionEntity", "",
            new String[0], "create:contraption", 0, false, "", ModDomain.Tier.L0_MAIN));
        // Create: Factory Controller runs spatially in L1_5_TOPOLOGY with leaf locks on
        // PromiseCounts/OrderableGaugeRegistry/ProductionOrderManager and host deferral for
        // pattern broadcasts and virtual redstone links.
        RULES.add(new Rule(
            "create-factory-controller",
            "io.github.nbcss.createfactorycontroller.content.block.FactoryControllerBlockEntity", "",
            new String[0], "createfactorycontroller:controller", 1, false,
            "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create trains/signals share a cross-dimension TrackGraph: isolate on one dedicated L1 lane.
        RULES.add(new Rule(
            "create-trains", "", "com.simibubi.create.content.trains.",
            new String[0], "create:trains", 1, true, "create:trains", ModDomain.Tier.L1_LANE));
        // Create chain conveyors use per-instance package locks, lock-free inbound queues, and
        // ordered routing-table locks: schedule in L1_5_TOPOLOGY with a 2-chunk (32-block) halo.
        RULES.add(new Rule(
            "create-chain-conveyor", "com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity", "",
            new String[0], "create:chain_conveyor", 2, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create belts share a controller-owned BeltInventory across up to 20 blocks (often crossing
        // chunk borders): group every segment under getController() with a 1-chunk halo.
        RULES.add(new Rule(
            "create-belt", "com.simibubi.create.content.kinetics.belt.BeltBlockEntity", "",
            new String[]{"getController()"}, "create:belt", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Mechanical arms reach up to 5 blocks across chunk boundaries; keep a 1-chunk halo.
        RULES.add(new Rule(
            "create-arm", "com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity", "",
            new String[0], "create:arm", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Connected mechanical crafters form multi-block crafting grids that share GroupedItems.
        RULES.add(new Rule(
            "create-crafter", "com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity", "",
            new String[0], "create:crafter", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Weighted ejectors launch items up to 32 blocks (2 chunks) onto distant belts/depots.
        RULES.add(new Rule(
            "create-ejector", "com.simibubi.create.content.logistics.depot.EjectorBlockEntity", "",
            new String[0], "create:ejector", 2, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create: Power Loader chunk loaders mutate an unsynchronized static ChunkLoadManager map.
        RULES.add(new Rule(
            "create-power-loader", "com.hlysine.create_power_loader.content.AbstractChunkLoaderBlockEntity", "",
            new String[0], "create_power_loader:chunk_loader", 0, false, "create_power_loader:chunk_loader", ModDomain.Tier.L1_LANE));
        // Create: Aeronautics ecosystem (Simulated, Aeronautics, Offroad) rules precede generic
        // Create kinetic rules so cross-SubLevel bridges, physics assemblers, and force actors
        // remain on L0_MAIN, shared managers isolate on dedicated L1 lanes, and local sensors,
        // redstone, kinetics, and small propellers run in L1_5_TOPOLOGY (sharded per SubLevel).
        RULES.add(new Rule(
            "simulated-swivel-bearing", "", "dev.simulated_team.simulated.content.blocks.swivel_bearing.",
            new String[0], "simulated:swivel", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-docking-connector", "dev.simulated_team.simulated.content.blocks.docking_connector.DockingConnectorBlockEntity", "",
            new String[0], "simulated:docking", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-physics-assembler", "dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlockEntity", "",
            new String[0], "simulated:assembler", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-void-anchor", "dev.simulated_team.simulated.content.blocks.void_anchor.VoidAnchorBlockEntity", "",
            new String[0], "simulated:void_anchor", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-merging-glue", "dev.simulated_team.simulated.content.blocks.merging_glue.MergingGlueBlockEntity", "",
            new String[0], "simulated:merging_glue", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-launched-plunger", "dev.simulated_team.simulated.content.entities.launched_plunger.LaunchedPlungerEntity", "",
            new String[0], "simulated:plunger", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-diagram", "dev.simulated_team.simulated.content.entities.diagram.DiagramEntity", "",
            new String[0], "simulated:diagram", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "aero-hot-air-burner", "dev.eriksonn.aeronautics.content.blocks.hot_air.hot_air_burner.HotAirBurnerBlockEntity", "",
            new String[0], "aeronautics:burner", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "aero-steam-vent", "dev.eriksonn.aeronautics.content.blocks.hot_air.steam_vent.SteamVentBlockEntity", "",
            new String[0], "aeronautics:steam_vent", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "aero-gust", "dev.eriksonn.aeronautics.content.blocks.hot_air.gust.GustEntity", "",
            new String[0], "aeronautics:gust", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "aero-propeller-bearing", "", "dev.eriksonn.aeronautics.content.blocks.propeller.bearing.",
            new String[0], "aeronautics:propeller_bearing", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "aero-potato-cannon", "dev.eriksonn.aeronautics.content.blocks.mounted_potato_cannon.MountedPotatoCannonBlockEntity", "",
            new String[0], "aeronautics:potato_cannon", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "offroad-wheel-mount", "dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity", "",
            new String[0], "offroad:wheel_mount", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "offroad-borehead-bearing", "dev.ryanhcode.offroad.content.blocks.borehead_bearing.BoreheadBearingBlockEntity", "",
            new String[0], "offroad:borehead", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "offroad-borehead-entity", "dev.ryanhcode.offroad.content.entities.BoreheadContraptionEntity", "",
            new String[0], "offroad:borehead_entity", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "simulated-magnet", "dev.simulated_team.simulated.content.blocks.redstone_magnet.RedstoneMagnetBlockEntity", "",
            new String[0], "simulated:magnet", 1, false, "simulated:magnet", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "simulated-rope", "", "dev.simulated_team.simulated.content.blocks.rope.",
            new String[0], "simulated:rope", 1, false, "simulated:rope", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "simulated-laser", "", "dev.simulated_team.simulated.content.blocks.lasers.",
            new String[0], "simulated:laser", 1, false, "simulated:laser", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "simulated-handle", "dev.simulated_team.simulated.content.blocks.handle.HandleBlockEntity", "",
            new String[0], "simulated:controls", 1, false, "simulated:controls", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "simulated-nav-table", "dev.simulated_team.simulated.content.blocks.nav_table.NavTableBlockEntity", "",
            new String[0], "simulated:controls", 1, false, "simulated:controls", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "simulated-linked-typewriter", "dev.simulated_team.simulated.content.blocks.redstone.linked_typewriter.LinkedTypewriterBlockEntity", "",
            new String[0], "simulated:controls", 1, false, "simulated:controls", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "aero-small-propeller", "", "dev.eriksonn.aeronautics.content.blocks.propeller.small.",
            new String[0], "aeronautics:propeller", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-analog-transmission", "dev.simulated_team.simulated.content.blocks.analog_transmission.AnalogTransmissionBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-torsion-spring", "dev.simulated_team.simulated.content.blocks.torsion_spring.TorsionSpringBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-auger-shaft", "dev.simulated_team.simulated.content.blocks.auger_shaft.AugerShaftBlockEntity", "",
            new String[0], "simulated:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-portable-engine", "dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-directional-gearshift", "dev.simulated_team.simulated.content.blocks.directional_gearshift.DirectionalGearshiftBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-redstone", "", "dev.simulated_team.simulated.content.blocks.redstone.",
            new String[0], "simulated:redstone", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-velocity-sensor", "dev.simulated_team.simulated.content.blocks.velocity_sensor.VelocitySensorBlockEntity", "",
            new String[0], "simulated:sensor", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-gimbal-sensor", "dev.simulated_team.simulated.content.blocks.gimbal_sensor.GimbalSensorBlockEntity", "",
            new String[0], "simulated:sensor", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-altitude-sensor", "dev.simulated_team.simulated.content.blocks.altitude_sensor.AltitudeSensorBlockEntity", "",
            new String[0], "simulated:sensor", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-absorber", "dev.simulated_team.simulated.content.blocks.absorber.AbsorberBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-spring", "dev.simulated_team.simulated.content.blocks.spring.SpringBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-steering-wheel", "dev.simulated_team.simulated.content.blocks.steering_wheel.SteeringWheelBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-throttle-lever", "dev.simulated_team.simulated.content.blocks.throttle_lever.ThrottleLeverBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "simulated-nameplate", "dev.simulated_team.simulated.content.blocks.nameplate.NameplateBlockEntity", "",
            new String[0], "simulated:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "offroad-rock-cutting-wheel", "dev.ryanhcode.offroad.content.blocks.rock_cutting_wheel.RockCuttingWheelBlockEntity", "",
            new String[0], "offroad:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Audited Create addon BEs precede create-kinetics so KineticBlockEntity does not shadow
        // them into cross-mod subclass L1 lanes; each listed class has zero mutable static state.
        RULES.add(new Rule(
            "createmoremachines-fluid-tank",
            "net.yxiao233.createmoremachines.api.content.fluid_tank.CMMFluidTankBlockEntity", "",
            new String[]{"getController()"}, "create:fluid_tank", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createmoremachines-deployer",
            "net.yxiao233.createmoremachines.api.content.mechanical.deployer.CMMDeployerBlockEntity", "",
            new String[0], "create:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createmoremachines-local", "", "net.yxiao233.createmoremachines.api.content.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-fantasizing-transporter",
            "dev.hail.create_fantasizing.block.transporter.TransporterEntity", "",
            new String[0], "create:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-fantasizing-tunnel", "", "dev.hail.create_fantasizing.block.chromatic_tunnel.",
            new String[0], "create:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createimp-batch-crafter",
            "com.molox.createimp.block.batch_mechanical_crafter.BatchMechanicalCrafterBlockEntity", "",
            new String[0], "create:crafter", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createimp-batch-repackager",
            "com.molox.createimp.block.batch_repackager.BatchRepackagerBlockEntity", "",
            new String[0], "create:logistics", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vintageimprovements-centrifuge",
            "com.negodya1.vintageimprovements.content.kinetics.centrifuge.CentrifugeBlockEntity", "",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "fluidlogistics-copper-basin",
            "com.yision.fluidlogistics.content.processing.copperBasin.CopperBasinBlockEntity", "",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "fluidlogistics-fluid-pump",
            "com.yision.fluidlogistics.content.fluids.fluidPump.FluidPumpBlockEntity", "",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createaddition-modular-accumulator",
            "com.mrh0.createaddition.blocks.modular_accumulator.ModularAccumulatorBlockEntity", "",
            new String[]{"getController()"}, "createaddition:modular_accumulator", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createaddition-rolling-mill",
            "com.mrh0.createaddition.blocks.rolling_mill.RollingMillBlockEntity", "",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "machinopolis-bulk-processor",
            "com.zanghero.machinopolis.content.bulkprocessor.BulkProcessorBlockEntity", "",
            new String[0], "create:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "cna-carbon-brushes",
            "org.antarcticgardens.cna.content.electricity.generation.brushes.CarbonBrushesBlockEntity", "",
            new String[0], "create:local", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-sequenced-arm",
            "io.github.Ling.create_sequenced_mechanical_arm.sequencedarm.SequencedArmBlockEntity", "",
            new String[0], "create:arm", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createenchantmentindustry-grindstone",
            "plus.dragons.createenchantmentindustry.common.kinetics.grindstone.GrindstoneDrainBlockEntity", "",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "createadditionallogistics-flexible-shaft",
            "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.flexible.FlexibleShaftBlockEntity", "",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create kinetic BEs: with per-KineticNetwork locks active, shard spatially per chunk
        // (border BEs still merge via buildBlockEntitySeedChunks) to eliminate 2,600-BE single islands.
        RULES.add(new Rule(
            "create-kinetics", "com.simibubi.create.content.kinetics.base.KineticBlockEntity", "",
            createKineticShardingEnabled() ? new String[0] : new String[]{"network"},
            "create:kinetic", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create chunk-local processing, fluid, steam engine, crusher, and local item logistics BEs
        // use optimistic radius 0 with chunk-border adjacency seeds; AdaptiveFootprintRegistry
        // auto-expands on any cross-island write.
        RULES.add(new Rule(
            "create-steam-engine", "", "com.simibubi.create.content.kinetics.steamEngine.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-crusher", "", "com.simibubi.create.content.kinetics.crusher.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-processing", "", "com.simibubi.create.content.processing.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Multi-block fluid tanks share one controller FluidTank and BoilerData across chunk borders.
        RULES.add(new Rule(
            "create-fluid-tank", "com.simibubi.create.content.fluids.tank.FluidTankBlockEntity", "",
            new String[]{"getController()"}, "create:fluid_tank", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-fluids", "", "com.simibubi.create.content.fluids.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-depot", "", "com.simibubi.create.content.logistics.depot.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-chute", "", "com.simibubi.create.content.logistics.chute.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-funnel", "", "com.simibubi.create.content.logistics.funnel.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Brass tunnels use ThreadLocal scratch collections in distribute() via PrtsCreateBrassTunnelConcurrentMixin:
        // schedule in L1_5_TOPOLOGY with 1-chunk halo so connected tunnel groups stay in one island.
        RULES.add(new Rule(
            "create-brass-tunnel", "com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity", "",
            new String[0], "create:brass_tunnel", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-tunnel", "", "com.simibubi.create.content.logistics.tunnel.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Multi-block item vaults share one controller ItemStackHandler across chunk borders.
        RULES.add(new Rule(
            "create-item-vault", "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity", "",
            new String[]{"getController()"}, "create:item_vault", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create: Connected multi-block item silos share one controller ItemStackHandler across chunk borders.
        RULES.add(new Rule(
            "create-connected-item-silo", "com.hlysine.create_connected.content.itemsilo.ItemSiloBlockEntity", "",
            new String[]{"getController()"}, "create_connected:item_silo", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-vault", "", "com.simibubi.create.content.logistics.vault.",
            new String[0], "create:local", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create 6.0 logistics network devices: GlobalLogisticsManager, LogisticsNetwork,
        // RequestPromiseQueue, and InventorySummary are thread-safe; schedule spatially in L1_5_TOPOLOGY.
        RULES.add(new Rule(
            "create-packager", "com.simibubi.create.content.logistics.packager.PackagerBlockEntity", "",
            new String[0], "create:logistics", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-package-port", "com.simibubi.create.content.logistics.packagePort.PackagePortBlockEntity", "",
            new String[0], "create:logistics", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-stock-checking", "com.simibubi.create.content.logistics.stockTicker.StockCheckingBlockEntity", "",
            new String[0], "create:logistics", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create schematicannons place blocks across a blueprint region: isolate on a dedicated L1 lane.
        RULES.add(new Rule(
            "create-schematicannon", "", "com.simibubi.create.content.schematics.cannon.",
            new String[0], "create:schematicannon", 2, false, "create:schematicannon", ModDomain.Tier.L1_LANE));
        // Create factory gauges and redstone links: RedstoneLinkNetworkHandler, FactoryPanel
        // unloaded-link cache, and addon caches (Wildcard / UnloadedLinkTickCache) are thread-safe.
        RULES.add(new Rule(
            "create-factory-panel", "com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity", "",
            new String[0], "create:factory_panel", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "create-redstone-link", "com.simibubi.create.content.redstone.link.RedstoneLinkBlockEntity", "",
            new String[0], "create:redstone_link", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Torchmaster feral flare lanterns place invisible light blocks far across chunk boundaries:
        // keep on host thread to avoid cross-island writes regardless of configured flare radius.
        RULES.add(new Rule(
            "torchmaster-feral-flare", "net.xalcon.torchmaster.blocks.FeralFlareLanternBlockEntity", "",
            new String[0], "torchmaster:feral_flare", 0, false, "", ModDomain.Tier.L0_MAIN));
        // Hundred Years War units, ships, siege engines, and workstations rely on main-thread-only
        // CrowdNeighbors/LocalSectionIndex/Settlement/Army managers; pin them to L0_MAIN while
        // keeping all vanilla and other modded domains running in parallel.
        RULES.add(new Rule(
            "hundred-years-war-host", "", "ydmsama.hundred_years_war.",
            new String[0], "hundred_years_war:host", 0, false, "", ModDomain.Tier.L0_MAIN));
        // Lootr containers share DataStorage decay/refresh tables guarded by PrtsLootrDataStorageGuardMixin:
        // shard spatially per chunk so thousands of loaded dungeon chests run across all workers.
        RULES.add(new Rule(
            "lootr-be", "", "noobanidus.mods.lootr.common.block.entity.",
            new String[0], "lootr:be", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Lootr chest minecarts use the exact same guarded LootrAPI provider tick path as Lootr BEs.
        RULES.add(new Rule(
            "lootr-entity", "", "noobanidus.mods.lootr.common.entity.",
            new String[0], "lootr:entity", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create seat entities are stationary (noPhysics=true, only check own blockPosition SeatBlock).
        RULES.add(new Rule(
            "create-seat", "com.simibubi.create.content.contraptions.actors.seat.SeatEntity", "",
            new String[0], "create:seat", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create super glue entities only copy prior coords in tick() and never read or write neighbor chunks.
        RULES.add(new Rule(
            "create-super-glue", "com.simibubi.create.content.contraptions.glue.SuperGlueEntity", "",
            new String[0], "create:super_glue", 0, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Create logistics package entities have no mutable static state and only run standard LivingEntity movement/drops.
        RULES.add(new Rule(
            "create-package", "com.simibubi.create.content.logistics.box.PackageEntity", "",
            new String[0], "create:package", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Guard Villagers guards have only immutable static descriptors and shard spatially.
        RULES.add(new Rule(
            "guardvillagers-guard", "tallestegg.guardvillagers.common.entities.Guard", "",
            new String[0], "guardvillagers:guard", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Alex's Mobs entities that lazily mutate static maps or touch cross-dimension/world data stay isolated.
        RULES.add(new Rule(
            "alexsmobs-mungus", "com.github.alexthe666.alexsmobs.entity.EntityMungus", "",
            new String[0], "alexsmobs:stateful", 1, false, "alexsmobs:stateful", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "alexsmobs-toucan", "com.github.alexthe666.alexsmobs.entity.EntityToucan", "",
            new String[0], "alexsmobs:stateful", 1, false, "alexsmobs:stateful", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "alexsmobs-pupfish", "com.github.alexthe666.alexsmobs.entity.EntityDevilsHolePupfish", "",
            new String[0], "alexsmobs:stateful", 1, false, "alexsmobs:stateful", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "alexsmobs-void-portal", "com.github.alexthe666.alexsmobs.entity.EntityVoidPortal", "",
            new String[0], "alexsmobs:stateful", 1, true, "alexsmobs:stateful", ModDomain.Tier.L1_LANE));
        RULES.add(new Rule(
            "alexsmobs-void-worm", "com.github.alexthe666.alexsmobs.entity.EntityVoidWorm", "",
            new String[0], "alexsmobs:stateful", 1, true, "alexsmobs:stateful", ModDomain.Tier.L1_LANE));
        // Stateless Alex's Mobs wildlife shards spatially with a 1-chunk halo instead of collapsing on one lane.
        RULES.add(new Rule(
            "alexsmobs-entity", "", "com.github.alexthe666.alexsmobs.entity.",
            new String[0], "alexsmobs:entity", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // MineColonies buildings keep colony-level topology; citizens shard into 2x2-chunk cells
        // when concurrent colony collection guards are enabled, with circuit-breaker fallback.
        RULES.add(new Rule(
            "minecolonies-building", "com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding", "",
            new String[]{"getColonyId()"}, "minecolonies:colony", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "minecolonies-citizen", "com.minecolonies.api.entity.citizen.AbstractEntityCitizen", "",
            minecoloniesCitizenShardingEnabled()
                ? new String[0] : new String[]{"getCitizenColonyHandler()", "getColonyId()"},
            minecoloniesCitizenShardingEnabled() ? "minecolonies:citizen-cell" : "minecolonies:colony",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY,
            new String[]{"getCitizenColonyHandler()", "getColonyId()"}, "minecolonies:colony"));
        RULES.add(new Rule(
            "minecolonies-sitting", "com.minecolonies.core.entity.other.SittingEntity", "",
            new String[0],
            minecoloniesCitizenShardingEnabled() ? "minecolonies:citizen-cell" : "minecolonies:colony",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // AE2 networked block entities share an IGrid across chunks and quantum-linked dimensions.
        RULES.add(new Rule(
            "ae2-grid-be", "appeng.blockentity.grid.AENetworkedBlockEntity", "",
            new String[]{"getMainNode()", "getGrid()"},
            "ae2:grid", 1, true, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Mekanism transmitters expose their DynamicNetwork via getTransmitter().getTransmitterNetwork().
        RULES.add(new Rule(
            "mekanism-transmitter", "mekanism.common.tile.transmitter.TileEntityTransmitter", "",
            new String[]{"getTransmitter()", "getTransmitterNetwork()"},
            "mekanism:net", 1, true, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Refined Storage network nodes share one Network across connected cables/storages.
        RULES.add(new Rule(
            "refinedstorage-node", "com.refinedmods.refinedstorage.common.api.support.network.NetworkNodeContainerProvider", "",
            new String[]{"getContainer()", "getNode()", "getNetwork()"},
            "rs:net", 1, true, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // FunctionalStorage ender drawers share cross-dimension frequency inventory.
        RULES.add(new Rule(
            "functionalstorage-ender", "com.buuz135.functionalstorage.block.tile.EnderDrawerTile", "",
            new String[]{"getFrequency()"},
            "functionalstorage:ender", 1, true, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // FunctionalStorage controllers and linked drawers share the controller BlockPos key.
        RULES.add(new Rule(
            "functionalstorage-controller", "com.buuz135.functionalstorage.block.tile.StorageControllerTile", "",
            new String[]{"getBlockPos()"},
            "functionalstorage:ctrl", 2, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "functionalstorage-drawer", "com.buuz135.functionalstorage.block.tile.ControllableDrawerTile", "",
            new String[]{"getControllerPos()"},
            "functionalstorage:ctrl", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Vanilla hoppers, crafters, and local ticking BEs admitted through BlockEntityParallelRuntime's
        // unified mod-DAG gate run alongside adjacent modded machines in L1_5_TOPOLOGY so vanilla BEs
        // inside heavy mod bases do not stall PreLaunchedBeDag behind the global vanilla BE barrier.
        RULES.add(new Rule(
            "vanilla-hopper-compat", "net.minecraft.world.level.block.entity.HopperBlockEntity",
            "net.minecraft.world.level.block.entity.", new String[0], "minecraft:hopper_compat",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vanilla-crafter-compat", "net.minecraft.world.level.block.entity.CrafterBlockEntity",
            "net.minecraft.world.level.block.entity.", new String[0], "minecraft:crafter_compat",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vanilla-furnace-compat", "net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity",
            "net.minecraft.world.level.block.entity.", new String[0], "minecraft:furnace_compat",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vanilla-brewing-compat", "net.minecraft.world.level.block.entity.BrewingStandBlockEntity",
            "net.minecraft.world.level.block.entity.", new String[0], "minecraft:brewing_compat",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vanilla-campfire-compat", "net.minecraft.world.level.block.entity.CampfireBlockEntity",
            "net.minecraft.world.level.block.entity.", new String[0], "minecraft:campfire_compat",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vanilla-daylight-compat", "net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity",
            "net.minecraft.world.level.block.entity.", new String[0], "minecraft:daylight_compat",
            1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Keep other vanilla block entities routed through compatTickers pinned to the host thread.
        RULES.add(new Rule(
            "vanilla-be-host", "", "net.minecraft.world.level.block.entity.",
            new String[0], "minecraft:be", 0, false, "", ModDomain.Tier.L0_MAIN));
        // Keep vanilla bosses pinned to the host thread even if routed through mod-topology resolution.
        RULES.add(new Rule(
            "vanilla-ender-dragon", "net.minecraft.world.entity.boss.enderdragon.EnderDragon",
            "net.minecraft.world.entity.", new String[0], "minecraft:boss", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "vanilla-wither-boss", "net.minecraft.world.entity.boss.wither.WitherBoss",
            "net.minecraft.world.entity.", new String[0], "minecraft:boss", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "vanilla-warden", "net.minecraft.world.entity.monster.warden.Warden",
            "net.minecraft.world.entity.", new String[0], "minecraft:boss", 0, false, "", ModDomain.Tier.L0_MAIN));
        // Vanilla mobs and vehicles routed via compat mod-AI or passenger paths shard spatially
        // instead of collapsing onto a single global lane:minecraft lock.
        RULES.add(new Rule(
            "vanilla-mob-spatial", "net.minecraft.world.entity.Mob",
            "net.minecraft.world.entity.", new String[0], "minecraft:mob", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        RULES.add(new Rule(
            "vanilla-boat-spatial", "net.minecraft.world.entity.vehicle.Boat",
            "net.minecraft.world.entity.", new String[0], "minecraft:vehicle", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
        // Hopper minecarts pull from multi-block modded inventories via NeoForge extractHook.
        RULES.add(new Rule(
            "vanilla-minecart-hopper-host", "net.minecraft.world.entity.vehicle.MinecartHopper",
            "net.minecraft.world.entity.", new String[0], "minecraft:vehicle", 0, false, "", ModDomain.Tier.L0_MAIN));
        RULES.add(new Rule(
            "vanilla-minecart-spatial", "net.minecraft.world.entity.vehicle.AbstractMinecart",
            "net.minecraft.world.entity.", new String[0], "minecraft:vehicle", 1, false, "", ModDomain.Tier.L1_5_TOPOLOGY));
    }

    /** Monotonic version bumped whenever rules or spatial-auto prefixes change. */
    public static int version() {
        return VERSION.get();
    }

    /** Returns true when {@code type}'s compiled binding has no reflective accessor chain so
     * spatial resolutions depend only on {@code (type, chunkKey, ruleVer, circuitVer, adaptiveVer)}. */
    public static boolean hasZeroAccessorChain(Class<?> type) {
        if (type == null) {
            return false;
        }
        CompiledBinding binding = bindings.get(type);
        if (binding.rule != null && "create-contraption".equals(binding.rule.ruleId())) {
            return false;
        }
        return binding.chain.length == 0 && binding.fallbackChain.length == 0;
    }

    /** Returns the current number of registered topology rules (built-in plus custom). */
    public static int ruleCount() {
        return bindings.rules.size();
    }

    /** Registers a custom declarative topology rule (for operator configs, adapters, or tests). */
    public static synchronized void registerRule(Rule rule) {
        if (rule == null) {
            return;
        }
        RULES.add(0, rule);
        // New adapters precede the active YAML until the next successful reload.
        configuredRuleOffset++;
        publishBindings();
    }

    /** Marks a package/class prefix as proven free of cross-instance mutable static writes so its
     * block entities qualify for tier A zero-adapter spatial auto-partitioning. */
    public static synchronized void registerSpatialAutoPrefix(String classOrPackagePrefix) {
        if (classOrPackagePrefix != null && !classOrPackagePrefix.isBlank()) {
            if (SPATIAL_AUTO_PREFIXES.add(classOrPackagePrefix.trim())) {
                publishBindings();
            }
        }
    }

    /** Returns a cached per-class circuit-breaker key so faults demote only the offending class
     * rather than serializing all healthy classes in the same mod. */
    public static String circuitKeyOf(Object instance) {
        if (instance == null) {
            return "unknown";
        }
        Class<?> type = instance.getClass();
        CompiledBinding binding = bindings.get(type);
        return binding.classCircuitKey;
    }

    /** Resolves tier, topology key, process mutex key, and halo radius for one live mod object. */
    public static Resolution resolve(Object instance, String worldId, BlockPos pos,
                                     long spatialComponentId, ModDomain.Kind domain) {
        if (instance == null) {
            return new Resolution(ModDomain.Tier.L0_MAIN, "unknown", "unknown", "unknown", "", "", 0, false);
        }
        Class<?> type = instance.getClass();
        CompiledBinding binding = bindings.get(type);

        String modId = binding.modId;
        String laneGroup = ModIdentityResolver.laneGroupOfMod(modId);
        String classKey = binding.classCircuitKey;
        if (binding.unsafeHost
                || ModCircuitBreaker.isHardPinnedL0(modId)
                || ModCircuitBreaker.isHardPinnedL0(laneGroup)) {
            return new Resolution(ModDomain.Tier.L0_MAIN, modId, laneGroup, classKey, "", "", 0, false);
        }

        if (binding.rule != null) {
            Rule r = binding.rule;
            ModDomain.Tier baseTier = r.tier();
            int baseRadius = r.footprintRadius();
            if (baseTier == ModDomain.Tier.L0_MAIN
                    && "create-contraption".equals(r.ruleId())
                    && instance instanceof net.minecraft.world.entity.Entity ce
                    && io.izzel.arclight.common.prts.support.PrtsModConcurrency.ContraptionSweptHelper
                        .isWorkerSafeStationaryContraption(ce)) {
                baseTier = ModDomain.Tier.L1_5_TOPOLOGY;
                baseRadius = 2;
            }
            ModDomain.Tier effective = ModCircuitBreaker.effectiveTier(classKey, domain, baseTier);
            effective = ModCircuitBreaker.effectiveTier(r.ruleId(), domain, effective);
            effective = ModCircuitBreaker.effectiveTier(laneGroup, domain, effective);
            if (effective == ModDomain.Tier.L0_MAIN) {
                return new Resolution(ModDomain.Tier.L0_MAIN, modId, laneGroup, classKey, "", "", 0, r.crossDimension());
            }
            if (effective == ModDomain.Tier.L1_LANE) {
                String mutex = r.fixedKey().isEmpty() ? "lane:" + laneGroup : "lane:" + r.fixedKey();
                return new Resolution(ModDomain.Tier.L1_LANE, modId, laneGroup, classKey,
                    mutex, mutex, Math.max(0, baseRadius), true);
            }
            int haloBoost = Math.max(
                ModCircuitBreaker.haloBoost(classKey, domain),
                Math.max(ModCircuitBreaker.haloBoost(r.ruleId(), domain),
                    ModCircuitBreaker.haloBoost(laneGroup, domain)));
            int effectiveRadius = Math.min(2, Math.max(0, baseRadius) + haloBoost);
            boolean useFallback = binding.fallbackChain.length > 0
                && (ModCircuitBreaker.useFallbackTopology(classKey, domain)
                    || ModCircuitBreaker.useFallbackTopology(r.ruleId(), domain)
                    || ModCircuitBreaker.useFallbackTopology(laneGroup, domain));
            String extracted;
            String keyPrefix;
            if (useFallback) {
                extracted = extractKey(instance, binding.fallbackChain);
                keyPrefix = !r.fallbackKeyPrefix().isEmpty() ? r.fallbackKeyPrefix() : r.keyPrefix();
            } else {
                extracted = binding.chain.length == 0 ? null : extractKey(instance, binding.chain);
                keyPrefix = r.keyPrefix();
            }
            String topoKey;
            int subLevelPlot = !r.crossDimension() ? resolveSubLevelPlotIndex(instance, pos) : -1;
            if (subLevelPlot >= 0) {
                topoKey = "sublevel:" + worldId + ":" + subLevelPlot;
            } else if (extracted != null && !extracted.isEmpty()) {
                topoKey = r.crossDimension()
                    ? keyPrefix + ":" + extracted
                    : keyPrefix + ":" + worldId + ":" + extracted;
            } else if (pos != null) {
                topoKey = "";
            } else {
                topoKey = "lane:" + laneGroup;
            }
            String mutex = r.crossDimension() ? "topo:" + topoKey : "";
            return new Resolution(effective, modId, laneGroup, classKey, topoKey, mutex,
                effectiveRadius, r.crossDimension());
        }

        if (binding.spatialAuto && (spatialComponentId != Long.MIN_VALUE || pos != null)) {
            ModDomain.Tier effective = ModCircuitBreaker.effectiveTier(classKey, domain, ModDomain.Tier.L1_5_TOPOLOGY);
            effective = ModCircuitBreaker.effectiveTier(laneGroup, domain, effective);
            if (effective == ModDomain.Tier.L1_5_TOPOLOGY || effective == ModDomain.Tier.L2_REGION) {
                int haloBoost = Math.max(
                    ModCircuitBreaker.haloBoost(classKey, domain),
                    ModCircuitBreaker.haloBoost(laneGroup, domain));
                int subLevelPlot = resolveSubLevelPlotIndex(instance, pos);
                String topoKey = subLevelPlot >= 0
                    ? "sublevel:" + worldId + ":" + subLevelPlot
                    : (spatialComponentId != Long.MIN_VALUE
                        ? "spatial:" + worldId + ":" + laneGroup + ":" + spatialComponentId
                        : "");
                return new Resolution(effective, modId, laneGroup, classKey, topoKey, "",
                    Math.min(2, haloBoost), false);
            }
            if (effective == ModDomain.Tier.L0_MAIN) {
                return new Resolution(ModDomain.Tier.L0_MAIN, modId, laneGroup, classKey, "", "", 0, false);
            }
        }

        ModDomain.Tier l1 = ModCircuitBreaker.effectiveTier(classKey, domain, ModDomain.Tier.L1_LANE);
        l1 = ModCircuitBreaker.effectiveTier(laneGroup, domain, l1);
        if (l1 == ModDomain.Tier.L0_MAIN) {
            return new Resolution(ModDomain.Tier.L0_MAIN, modId, laneGroup, classKey, "", "", 0, false);
        }
        String laneKey = "lane:" + laneGroup;
        int laneRadius = domain == ModDomain.Kind.BLOCK_ENTITY ? 0 : 1;
        return new Resolution(ModDomain.Tier.L1_LANE, modId, laneGroup, classKey, laneKey, laneKey, laneRadius, true);
    }

    private static int resolveSubLevelPlotIndex(Object instance, BlockPos pos) {
        if (!io.izzel.arclight.common.prts.support.PrtsSableBridge.isAvailable()) {
            return -1;
        }
        if (instance instanceof net.minecraft.world.level.block.entity.BlockEntity be && pos != null) {
            return io.izzel.arclight.common.prts.support.PrtsSableBridge.plotIndexAt(
                be.getLevel(), pos.getX() >> 4, pos.getZ() >> 4);
        }
        if (instance instanceof net.minecraft.world.entity.Entity entity) {
            return io.izzel.arclight.common.prts.support.PrtsSableBridge.entitySubLevelPlotIndex(entity);
        }
        return -1;
    }

    private static final String TAG = "§b[PRTS]§r ";

    /** Builds concise, color-coded operator diagnostics for {@code /prts kernel modcompat}. */
    public static List<String> diagnosticLines() {
        List<String> lines = new ArrayList<>(10);
        boolean active = io.izzel.arclight.common.prts.kernel.config.KernelSettings.modParallel();
        ModTopologyWaveRuntime.Stats wave = ModTopologyWaveRuntime.stats();
        ModCircuitBreaker.Snapshot cb = ModCircuitBreaker.snapshot();
        ModIdentityResolver.LaneCollapseReport collapse = ModIdentityResolver.laneCollapseReport(0.20d);
        ModEventAndPluginRouter.Stats ev = ModEventAndPluginRouter.stats();
        RuntimeClassSafetyAnalyzer.Stats asmStats = RuntimeClassSafetyAnalyzer.stats();

        lines.add(TAG + "§b=== Mod Parallel Compatibility ===");
        if (!active) {
            lines.add(TAG + "§7Status: §eDisabled §7(set §ffeatures.mod-parallel: true §7in prts-config/kernel.yml)");
            lines.add(TAG + "§7Built-in Rules: §f" + builtInRuleCount
                + " §7rules ready (Create, MineColonies, AE2, Mekanism, RS, ...)");
            return lines;
        }

        lines.add(TAG + "§7Status: §aActive §7| §f" + collapse.totalMods()
            + " §7mods active (" + builtInRuleCount + " built-in rules)");

        long waves = wave.wavesExecuted();
        long avgIslands = waves > 0L ? Math.round((double) wave.islandsExecuted() / waves) : 0L;
        lines.add(TAG + "§7Throughput: §f" + formatCount(wave.unitsExecuted())
            + " §7ticks offloaded | §f" + formatCount(waves)
            + " §7waves (avg §f" + avgIslands + " §7islands/wave)");
        appendHeaviestIslandLine(lines, "Top BE Island",
            ModTopologyWaveRuntime.heaviestIsland(ModDomain.Kind.BLOCK_ENTITY));
        appendHeaviestIslandLine(lines, "Top Entity Island",
            ModTopologyWaveRuntime.heaviestIsland(ModDomain.Kind.ENTITY));
        lines.addAll(io.izzel.arclight.common.prts.kernel.domain.region.RegionBudgetScheduler.diagnosticLines());

        List<Map.Entry<String, ModDomain.Tier>> downgrades = new ArrayList<>();
        for (Map.Entry<String, ModDomain.Tier> entry : cb.activeOverrides().entrySet()) {
            ModDomain.Tier t = entry.getValue();
            if (t == ModDomain.Tier.L1_LANE || t == ModDomain.Tier.L0_MAIN) {
                downgrades.add(entry);
            }
        }
        if (cb.totalExceptions() == 0L && downgrades.isEmpty()) {
            lines.add(TAG + "§7Safety: §aHealthy §7(0 faults, 0 auto-downgrades)");
        } else {
            String color = cb.totalExceptions() > 0L ? "§e" : "§a";
            lines.add(TAG + "§7Safety: " + color + downgrades.size() + " auto-downgraded §7("
                + cb.totalExceptions() + " isolated faults)");
            int shown = 0;
            for (Map.Entry<String, ModDomain.Tier> entry : downgrades) {
                if (++shown > 8) {
                    lines.add(TAG + "  §7(" + (downgrades.size() - 8) + " more)");
                    break;
                }
                lines.add(TAG + "  §8- §f" + shortOverrideLabel(entry.getKey())
                    + " §7-> " + describeTier(entry.getValue()));
            }
        }

        if (asmStats.analyzedClasses() > 0L) {
            lines.add(TAG + "§7Auto-Analysis: §a" + asmStats.statelessClasses() + " §7parallel-safe | §e"
                + asmStats.statefulClasses() + " §7lane-isolated | §f" + asmStats.unsafeClasses()
                + " §7main-thread only");
        }
        int admitted = ev.admittedPlugins().size();
        if (admitted > 0 || ev.pluginLaneDispatched() > 0L) {
            lines.add(TAG + "§7Plugins: §f" + admitted + " §7admitted ("
                + formatCount(ev.pluginLaneDispatched()) + " parallel, "
                + formatCount(ev.pluginHostFallbacks()) + " host)");
        } else {
            lines.add(TAG + "§7Plugins: §70 admitted for parallel events");
        }
        return lines;
    }

    private static void appendHeaviestIslandLine(List<String> lines, String title,
                                                 ModTopologyWaveRuntime.HeaviestIsland top) {
        if (top == null || top.waveTotalNanos() <= 0L) {
            return;
        }
        double sharePct = (100.0d * top.emaNanos()) / top.waveTotalNanos();
        double ms = top.emaNanos() / 1_000_000.0d;
        String shareColor = sharePct >= 50.0d ? "§c" : (sharePct >= 35.0d ? "§e" : "§a");
        String dagTag = top.chunkDag() ? " §b[chunkDAG]" : "";
        lines.add(String.format(java.util.Locale.ROOT,
            TAG + "§7%s: §f%s §7(%d units, %d chunks, ~x=%d z=%d)%s §7| %s%.2f ms/t (%.0f%% of %d islands)",
            title, shortIslandLabel(top.label()), top.units(), top.chunks(),
            top.centerBlockX(), top.centerBlockZ(), dagTag, shareColor, ms, sharePct, top.waveIslands()));
    }

    private static String shortIslandLabel(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "unknown";
        }
        String s = raw.startsWith("cls:") ? raw.substring(4) : raw;
        int dot = s.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < s.length() && s.indexOf(':') < 0) {
            return s.substring(dot + 1);
        }
        int idx = s.indexOf(":minecraft:");
        if (idx > 0) {
            return s.substring(0, idx);
        }
        int c2 = s.indexOf(':', s.indexOf(':') + 1);
        return c2 > 0 ? s.substring(0, c2) : s;
    }

    private static String formatCount(long count) {
        if (count >= 1_000_000L) {
            return String.format(java.util.Locale.ROOT, "%.2fM", count / 1_000_000.0d);
        }
        if (count >= 10_000L) {
            return String.format(java.util.Locale.ROOT, "%.1fK", count / 1_000.0d);
        }
        return String.format(java.util.Locale.ROOT, "%,d", count);
    }

    private static String shortOverrideLabel(String key) {
        String s = key;
        if (s.startsWith("cls:")) {
            s = s.substring(4);
        }
        int colon = s.lastIndexOf(':');
        if (colon > 0) {
            s = s.substring(0, colon);
        }
        int dot = s.lastIndexOf('.');
        return dot >= 0 && dot + 1 < s.length() ? s.substring(dot + 1) : s;
    }

    private static String describeTier(ModDomain.Tier tier) {
        return switch (tier) {
            case L0_MAIN -> "§cMain thread";
            case L1_LANE -> "§eSerialized lane";
            case L1_5_TOPOLOGY -> "§aTopology parallel";
            case L2_REGION -> "§aRegion parallel";
        };
    }

    /** Restores built-in rules and clears dynamic prefixes (intended for tests). */
    public static synchronized void resetForTests() {
        RULES.clear();
        SPATIAL_AUTO_PREFIXES.clear();
        clearConfiguration();
        registerBuiltInRules();
        OBJECT_IDS.clear();
        publishBindings();
    }

    private static String extractKey(Object root, CompiledAccessor[] chain) {
        if (chain == null || chain.length == 0) {
            return null;
        }
        Object cur = root;
        for (CompiledAccessor acc : chain) {
            if (cur == null) {
                return null;
            }
            try {
                if (acc.handle != null) {
                    cur = acc.handle.invoke(cur);
                } else {
                    cur = invokeDynamicStep(cur, acc.step);
                }
            } catch (Throwable ignored) {
                return null;
            }
        }
        if (cur == null) {
            return null;
        }
        if (cur instanceof BlockPos bp) {
            return Long.toString(bp.asLong());
        }
        if (cur instanceof Number || cur instanceof CharSequence
                || cur instanceof java.util.UUID || cur instanceof ResourceLocation) {
            String s = cur.toString();
            return s.isEmpty() ? null : s;
        }
        return Long.toString(stableObjectId(cur));
    }

    /** Assigns a stable non-colliding numeric id per live network object (e.g. AE2 IGrid). */
    public static long stableObjectId(Object obj) {
        return obj == null ? 0L : OBJECT_IDS.computeIfAbsent(obj, ignored -> IDENTITY_SEQ.getAndIncrement());
    }

    private static CompiledBinding compileBinding(Class<?> type, Bindings policy) {
        String modId = ModIdentityResolver.modIdOf(type);
        String name = type.getName();
        String classCircuitKey = "cls:" + name;
        if (isPinnedL0Package(name, policy.pins)) {
            return new CompiledBinding(null, modId, classCircuitKey, false, true,
                new CompiledAccessor[0], new CompiledAccessor[0]);
        }
        for (Rule r : policy.rules) {
            if (matchesRule(type, name, r)) {
                if (requiresCrossModSubclassAudit(name, r)) {
                    RuntimeClassSafetyAnalyzer.Profile subSafety =
                        RuntimeClassSafetyAnalyzer.analyzeUntil(type, r.baseClassName());
                    if (subSafety.tier() == RuntimeClassSafetyAnalyzer.SafetyTier.UNSAFE_HOST) {
                        return new CompiledBinding(null, modId, classCircuitKey, false, true,
                            new CompiledAccessor[0], new CompiledAccessor[0]);
                    }
                    if (!subSafety.isStatelessLocal()) {
                        Rule laneRule = new Rule(
                            r.ruleId() + ":addon-lane:" + modId, "", "",
                            new String[0], modId, r.footprintRadius(), true, modId, ModDomain.Tier.L1_LANE);
                        return new CompiledBinding(laneRule, modId, classCircuitKey, false, false,
                            new CompiledAccessor[0], new CompiledAccessor[0]);
                    }
                }
                CompiledAccessor[] chain = compileChain(type, r.accessorChain());
                CompiledAccessor[] fallbackChain = compileChain(type, r.fallbackAccessorChain());
                return new CompiledBinding(r, modId, classCircuitKey, false, false, chain, fallbackChain);
            }
        }
        boolean spatial = false;
        for (String prefix : policy.prefixes) {
            if (name.startsWith(prefix)) {
                spatial = true;
                break;
            }
        }
        boolean unsafeHost = false;
        if (!spatial && !name.startsWith("net.minecraft.")
                && !name.startsWith("io.izzel.arclight.")
                && !name.startsWith("java.")) {
            RuntimeClassSafetyAnalyzer.Profile safety = RuntimeClassSafetyAnalyzer.analyze(type);
            if (safety.tier() == RuntimeClassSafetyAnalyzer.SafetyTier.UNSAFE_HOST) {
                unsafeHost = true;
            } else if (safety.isStatelessLocal()) {
                spatial = true;
            }
        }
        return new CompiledBinding(null, modId, classCircuitKey, spatial, unsafeHost,
            new CompiledAccessor[0], new CompiledAccessor[0]);
    }

    private static boolean requiresCrossModSubclassAudit(String className, Rule rule) {
        if (!rule.tier().allowsParallelWave() || rule.baseClassName().isEmpty()
            || className.equals(rule.baseClassName())) {
            return false;
        }
        return !sameModNamespace(className, rule.baseClassName());
    }

    private static boolean sameModNamespace(String a, String b) {
        String nsA = modNamespaceOf(a);
        String nsB = modNamespaceOf(b);
        return !nsA.isEmpty() && nsA.equals(nsB);
    }

    private static String modNamespaceOf(String className) {
        if (className == null || className.isEmpty()) {
            return "";
        }
        int d1 = className.indexOf('.');
        if (d1 < 0) {
            return className;
        }
        int d2 = className.indexOf('.', d1 + 1);
        if (d2 < 0) {
            return className;
        }
        String first = className.substring(0, d1);
        boolean genericTld = "com".equals(first) || "net".equals(first) || "org".equals(first)
            || "io".equals(first) || "dev".equals(first) || "me".equals(first);
        if (!genericTld) {
            return className.substring(0, d2);
        }
        int d3 = className.indexOf('.', d2 + 1);
        if (d3 < 0) {
            return className.substring(0, d2);
        }
        String second = className.substring(d1 + 1, d2);
        if ("minecolonies".equals(second)) {
            return className.substring(0, d2);
        }
        return className.substring(0, d3);
    }


    private static boolean matchesRule(Class<?> type, String className, Rule rule) {
        boolean hasPkg = !rule.packagePrefix().isEmpty();
        boolean hasBase = !rule.baseClassName().isEmpty();
        if (hasPkg && hasBase) {
            return className.startsWith(rule.packagePrefix())
                && hasTypeInHierarchy(type, rule.baseClassName());
        }
        if (hasPkg && className.startsWith(rule.packagePrefix())) {
            return true;
        }
        if (hasBase) {
            return hasTypeInHierarchy(type, rule.baseClassName());
        }
        return false;
    }

    private static boolean hasTypeInHierarchy(Class<?> type, String targetName) {
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            if (cur.getName().equals(targetName)) {
                return true;
            }
            for (Class<?> iface : cur.getInterfaces()) {
                if (hasInterfaceInHierarchy(iface, targetName)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasInterfaceInHierarchy(Class<?> iface, String targetName) {
        if (iface.getName().equals(targetName)) {
            return true;
        }
        for (Class<?> parent : iface.getInterfaces()) {
            if (hasInterfaceInHierarchy(parent, targetName)) {
                return true;
            }
        }
        return false;
    }

    private static CompiledAccessor[] compileChain(Class<?> rootType, String[] steps) {
        if (steps == null || steps.length == 0) {
            return new CompiledAccessor[0];
        }
        List<CompiledAccessor> out = new ArrayList<>(steps.length);
        Class<?> currentType = rootType;
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        for (String step : steps) {
            MethodHandle mh = null;
            if (currentType != null) {
                try {
                    if (step.endsWith("()")) {
                        String methodName = step.substring(0, step.length() - 2);
                        Method m = findNoArgMethod(currentType, methodName);
                        if (m != null) {
                            m.setAccessible(true);
                            mh = lookup.unreflect(m);
                            currentType = m.getReturnType();
                        } else {
                            currentType = null;
                        }
                    } else {
                        Field f = findField(currentType, step);
                        if (f != null) {
                            f.setAccessible(true);
                            mh = lookup.unreflectGetter(f);
                            currentType = f.getType();
                        } else {
                            currentType = null;
                        }
                    }
                } catch (Throwable ignored) {
                    mh = null;
                    currentType = null;
                }
            }
            out.add(new CompiledAccessor(step, mh));
        }
        return out.toArray(new CompiledAccessor[0]);
    }

    private static Object invokeDynamicStep(Object target, String step) throws Throwable {
        if (step.endsWith("()")) {
            Method m = findNoArgMethod(target.getClass(), step.substring(0, step.length() - 2));
            if (m == null) {
                return null;
            }
            m.setAccessible(true);
            return m.invoke(target);
        }
        Field f = findField(target.getClass(), step);
        if (f == null) {
            return null;
        }
        f.setAccessible(true);
        return f.get(target);
    }

    private static Method findNoArgMethod(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (Throwable ignored) {
        }
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                return cur.getDeclaredMethod(name);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                return cur.getDeclaredField(name);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
