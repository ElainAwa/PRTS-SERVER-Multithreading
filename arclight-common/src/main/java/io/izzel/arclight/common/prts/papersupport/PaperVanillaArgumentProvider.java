/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.collect.Range;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.argument.SignedMessageResolver;
import io.papermc.paper.command.brigadier.argument.predicate.ItemStackPredicate;
import io.papermc.paper.command.brigadier.argument.range.DoubleRangeProvider;
import io.papermc.paper.command.brigadier.argument.range.IntegerRangeProvider;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.FinePositionResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.PlayerProfileListResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.entity.LookAnchor;
import io.papermc.paper.math.BlockPosition;
import io.papermc.paper.math.FinePosition;
import io.papermc.paper.math.Position;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import net.kyori.adventure.chat.SignedMessage;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.minecraft.advancements.critereon.MinMaxBounds;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.arguments.ColorArgument;
import net.minecraft.commands.arguments.ComponentArgument;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameModeArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.commands.arguments.HeightmapTypeArgument;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.commands.arguments.ObjectiveCriteriaArgument;
import net.minecraft.commands.arguments.RangeArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.commands.arguments.ResourceKeyArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.ScoreboardSlotArgument;
import net.minecraft.commands.arguments.StyleArgument;
import net.minecraft.commands.arguments.TemplateMirrorArgument;
import net.minecraft.commands.arguments.TemplateRotationArgument;
import net.minecraft.commands.arguments.TimeArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.blocks.BlockInput;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemPredicateArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.craftbukkit.v.CraftHeightMap;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.CraftBlockStates;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.scoreboard.CraftCriteria;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Wraps vanilla command argument types for Paper Brigadier commands.
 */
public final class PaperVanillaArgumentProvider {

    public PaperVanillaArgumentProvider() {
    }

    public ArgumentType<EntitySelectorArgumentResolver> entity() {
        return wrap(EntityArgument.entity(), selector -> source -> List.of(
                ((EntityBridge) selector.findSingleEntity(PaperBrigadierCommandSource.vanilla(source)))
                        .bridge$getBukkitEntity()
        ));
    }

    public ArgumentType<EntitySelectorArgumentResolver> entities() {
        return wrap(EntityArgument.entities(), selector -> source -> bukkitEntities(
                selector.findEntities(PaperBrigadierCommandSource.vanilla(source))
        ));
    }

    public ArgumentType<PlayerSelectorArgumentResolver> player() {
        return wrap(EntityArgument.player(), selector -> source -> List.of(
                (org.bukkit.entity.Player) ((EntityBridge) selector.findSinglePlayer(
                        PaperBrigadierCommandSource.vanilla(source))).bridge$getBukkitEntity()
        ));
    }

    public ArgumentType<PlayerSelectorArgumentResolver> players() {
        return wrap(EntityArgument.players(), selector -> source -> {
            List<org.bukkit.entity.Player> players = new ArrayList<>();
            for (var player : selector.findPlayers(PaperBrigadierCommandSource.vanilla(source))) {
                players.add((org.bukkit.entity.Player) ((EntityBridge) player).bridge$getBukkitEntity());
            }
            return players;
        });
    }

    public ArgumentType<PlayerProfileListResolver> playerProfiles() {
        return wrap(GameProfileArgument.gameProfile(), result -> source -> {
            List<com.destroystokyo.paper.profile.PlayerProfile> profiles = new ArrayList<>();
            for (var profile : result.getNames(PaperBrigadierCommandSource.vanilla(source))) {
                profiles.add(new PaperGameProfile(profile));
            }
            return profiles;
        });
    }

    public ArgumentType<BlockPositionResolver> blockPosition() {
        return wrap(BlockPosArgument.blockPos(), coordinates -> source -> {
            BlockPos pos = coordinates.getBlockPos(PaperBrigadierCommandSource.vanilla(source));
            return Position.block(pos.getX(), pos.getY(), pos.getZ());
        });
    }

    public ArgumentType<FinePositionResolver> finePosition(boolean centerIntegers) {
        return wrap(Vec3Argument.vec3(centerIntegers), coordinates -> source -> {
            Vec3 pos = coordinates.getPosition(PaperBrigadierCommandSource.vanilla(source));
            return Position.fine(pos.x, pos.y, pos.z);
        });
    }

    public ArgumentType<BlockState> blockState() {
        return wrap(BlockStateArgument.block(buildContext()), input -> {
            BlockState snapshot = CraftBlockStates.getBlockState(
                    ArclightServer.getMinecraftServer().overworld(),
                    BlockPos.ZERO,
                    input.getState(),
                    blockTag(input)
            );
            if (snapshot instanceof CraftBlockEntityState<?> blockEntity && blockTag(input) != null) {
                blockEntity.loadData(blockTag(input));
            }
            return snapshot;
        });
    }

    public ArgumentType<ItemStack> itemStack() {
        return wrap(
                ItemArgument.item(buildContext()),
                input -> CraftItemStack.asBukkitCopy(input.createItemStack(1, true))
        );
    }

    public ArgumentType<ItemStackPredicate> itemStackPredicate() {
        return wrap(ItemPredicateArgument.itemPredicate(buildContext()),
                predicate -> item -> predicate.test(CraftItemStack.asNMSCopy(item)));
    }

    public ArgumentType<NamedTextColor> namedColor() {
        return wrap(ColorArgument.color(), formatting -> NamedTextColor.namedColor(formatting.getColor()));
    }

    public ArgumentType<Component> component() {
        return wrap(ComponentArgument.textComponent(buildContext()), PaperAdventure::toAdventure);
    }

    public ArgumentType<Style> style() {
        return wrap(StyleArgument.style(buildContext()), style ->
                PaperAdventure.toAdventure(net.minecraft.network.chat.Component.empty().withStyle(style)).style());
    }

    public ArgumentType<SignedMessageResolver> signedMessage() {
        return wrap(MessageArgument.message(), PaperSignedMessageResolver::new);
    }

    public ArgumentType<DisplaySlot> scoreboardDisplaySlot() {
        return wrap(ScoreboardSlotArgument.displaySlot(), PaperVanillaArgumentProvider::bukkitSlot);
    }

    public ArgumentType<NamespacedKey> namespacedKey() {
        return wrap(ResourceLocationArgument.id(), CraftNamespacedKey::fromMinecraft);
    }

    public ArgumentType<Key> key() {
        return wrap(ResourceLocationArgument.id(), CraftNamespacedKey::fromMinecraft);
    }

    public ArgumentType<IntegerRangeProvider> integerRange() {
        return wrap(RangeArgument.intRange(), bounds -> () -> toRange(bounds));
    }

    public ArgumentType<DoubleRangeProvider> doubleRange() {
        return wrap(RangeArgument.floatRange(), bounds -> () -> toRange(bounds));
    }

    public ArgumentType<World> world() {
        return wrap(DimensionArgument.dimension(), location -> {
            MinecraftServer server = ArclightServer.getMinecraftServer();
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
            if (level == null) {
                throw new IllegalArgumentException("Unknown dimension " + location);
            }
            return ((WorldBridge) level).bridge$getWorld();
        });
    }

    public ArgumentType<GameMode> gameMode() {
        return wrap(GameModeArgument.gameMode(), type -> GameMode.getByValue(type.getId()));
    }

    public ArgumentType<HeightMap> heightMap() {
        return wrap(HeightmapTypeArgument.heightmap(), CraftHeightMap::fromNMS);
    }

    public ArgumentType<UUID> uuid() {
        return wrap(UuidArgument.uuid(), value -> value);
    }

    public ArgumentType<Criteria> objectiveCriteria() {
        return wrap(ObjectiveCriteriaArgument.criteria(), criteria -> CraftCriteria.getFromBukkit(criteria.getName()));
    }

    public ArgumentType<LookAnchor> entityAnchor() {
        return wrap(EntityAnchorArgument.anchor(), anchor -> LookAnchor.valueOf(anchor.name()));
    }

    public ArgumentType<Integer> time(int minTicks) {
        return wrap(TimeArgument.time(minTicks), value -> value);
    }

    public ArgumentType<Mirror> templateMirror() {
        return wrap(TemplateMirrorArgument.templateMirror(), mirror -> Mirror.valueOf(mirror.name()));
    }

    public ArgumentType<StructureRotation> templateRotation() {
        return wrap(
                TemplateRotationArgument.templateRotation(),
                rotation -> StructureRotation.valueOf(rotation.name())
        );
    }

    public <T> ArgumentType<TypedKey<T>> resourceKey(RegistryKey<T> registryKey) {
        return wrap(ResourceKeyArgument.key(nmsRegistry(registryKey)), nmsKey ->
                TypedKey.create(registryKey, CraftNamespacedKey.fromMinecraft(nmsKey.location())));
    }

    @SuppressWarnings("unchecked")
    public <T> ArgumentType<T> resource(RegistryKey<T> registryKey) {
        return wrap(ResourceArgument.resource(buildContext(), nmsRegistry(registryKey)), holder -> {
            NamespacedKey key = CraftNamespacedKey.fromMinecraft(holder.key().location());
            RegistryKey<Keyed> keyedKey = (RegistryKey<Keyed>) (RegistryKey<?>) registryKey;
            T value = (T) RegistryAccess.registryAccess().getRegistry(keyedKey).get(key);
            if (value == null) {
                throw new IllegalArgumentException("Unknown registry value " + key);
            }
            return value;
        });
    }

    private static DisplaySlot bukkitSlot(net.minecraft.world.scores.DisplaySlot slot) {
        return switch (slot) {
            case LIST -> DisplaySlot.PLAYER_LIST;
            case SIDEBAR -> DisplaySlot.SIDEBAR;
            case BELOW_NAME -> DisplaySlot.BELOW_NAME;
            default -> DisplaySlot.valueOf("SIDEBAR_" + slot.name());
        };
    }

    private static CommandBuildContext buildContext() {
        MinecraftServer server = ArclightServer.getMinecraftServer();
        return CommandBuildContext.simple(server.registryAccess(), server.getWorldData().enabledFeatures());
    }

    private static List<org.bukkit.entity.Entity> bukkitEntities(
            Collection<? extends net.minecraft.world.entity.Entity> entities
    ) {
        List<org.bukkit.entity.Entity> converted = new ArrayList<>(entities.size());
        for (net.minecraft.world.entity.Entity entity : entities) {
            converted.add(((EntityBridge) entity).bridge$getBukkitEntity());
        }
        return converted;
    }

    private static <N extends Number & Comparable<N>, T> Range<N> toRange(MinMaxBounds<N> bounds) {
        if (bounds.isAny()) {
            return Range.all();
        }
        if (bounds.min().isPresent() && bounds.max().isPresent()) {
            return Range.closed(bounds.min().get(), bounds.max().get());
        }
        if (bounds.max().isPresent()) {
            return Range.atMost(bounds.max().get());
        }
        if (bounds.min().isPresent()) {
            return Range.atLeast(bounds.min().get());
        }
        throw new IllegalStateException("Range bounds are empty");
    }

    private static net.minecraft.nbt.CompoundTag blockTag(BlockInput input) {
        try {
            Field field = BlockInput.class.getDeclaredField("tag");
            field.setAccessible(true);
            return (net.minecraft.nbt.CompoundTag) field.get(input);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static ResourceKey<? extends net.minecraft.core.Registry<Object>> nmsRegistry(RegistryKey<?> registryKey) {
        ResourceKey<?> key = NMS_REGISTRIES.get(registryKey.key());
        if (key == null) {
            throw new IllegalArgumentException(registryKey + " is not a valid registry key");
        }
        return (ResourceKey<? extends net.minecraft.core.Registry<Object>>) key;
    }

    private static final java.util.Map<Key, ResourceKey<?>> NMS_REGISTRIES = new java.util.HashMap<>();

    static {
        NMS_REGISTRIES.put(RegistryKey.GAME_EVENT.key(), Registries.GAME_EVENT);
        NMS_REGISTRIES.put(RegistryKey.STRUCTURE_TYPE.key(), Registries.STRUCTURE_TYPE);
        NMS_REGISTRIES.put(RegistryKey.INSTRUMENT.key(), Registries.INSTRUMENT);
        NMS_REGISTRIES.put(RegistryKey.MOB_EFFECT.key(), Registries.MOB_EFFECT);
        NMS_REGISTRIES.put(RegistryKey.BLOCK.key(), Registries.BLOCK);
        NMS_REGISTRIES.put(RegistryKey.ITEM.key(), Registries.ITEM);
        NMS_REGISTRIES.put(RegistryKey.CAT_VARIANT.key(), Registries.CAT_VARIANT);
        NMS_REGISTRIES.put(RegistryKey.FROG_VARIANT.key(), Registries.FROG_VARIANT);
        NMS_REGISTRIES.put(RegistryKey.VILLAGER_PROFESSION.key(), Registries.VILLAGER_PROFESSION);
        NMS_REGISTRIES.put(RegistryKey.VILLAGER_TYPE.key(), Registries.VILLAGER_TYPE);
        NMS_REGISTRIES.put(RegistryKey.MAP_DECORATION_TYPE.key(), Registries.MAP_DECORATION_TYPE);
        NMS_REGISTRIES.put(RegistryKey.MENU.key(), Registries.MENU);
        NMS_REGISTRIES.put(RegistryKey.BIOME.key(), Registries.BIOME);
        NMS_REGISTRIES.put(RegistryKey.STRUCTURE.key(), Registries.STRUCTURE);
        NMS_REGISTRIES.put(RegistryKey.TRIM_MATERIAL.key(), Registries.TRIM_MATERIAL);
        NMS_REGISTRIES.put(RegistryKey.TRIM_PATTERN.key(), Registries.TRIM_PATTERN);
        NMS_REGISTRIES.put(RegistryKey.DAMAGE_TYPE.key(), Registries.DAMAGE_TYPE);
        NMS_REGISTRIES.put(RegistryKey.WOLF_VARIANT.key(), Registries.WOLF_VARIANT);
        NMS_REGISTRIES.put(RegistryKey.ENCHANTMENT.key(), Registries.ENCHANTMENT);
        NMS_REGISTRIES.put(RegistryKey.JUKEBOX_SONG.key(), Registries.JUKEBOX_SONG);
        NMS_REGISTRIES.put(RegistryKey.BANNER_PATTERN.key(), Registries.BANNER_PATTERN);
        NMS_REGISTRIES.put(RegistryKey.PAINTING_VARIANT.key(), Registries.PAINTING_VARIANT);
        NMS_REGISTRIES.put(RegistryKey.ATTRIBUTE.key(), Registries.ATTRIBUTE);
        NMS_REGISTRIES.put(RegistryKey.ENTITY_TYPE.key(), Registries.ENTITY_TYPE);
        NMS_REGISTRIES.put(RegistryKey.PARTICLE_TYPE.key(), Registries.PARTICLE_TYPE);
        NMS_REGISTRIES.put(RegistryKey.POTION.key(), Registries.POTION);
        NMS_REGISTRIES.put(RegistryKey.SOUND_EVENT.key(), Registries.SOUND_EVENT);
        NMS_REGISTRIES.put(RegistryKey.MEMORY_MODULE_TYPE.key(), Registries.MEMORY_MODULE_TYPE);
        NMS_REGISTRIES.put(RegistryKey.FLUID.key(), Registries.FLUID);
    }

    private static <B, P> ArgumentType<P> wrap(ArgumentType<B> base, Converter<B, P> converter) {
        return new NativeWrapper<>(base, converter);
    }

    @FunctionalInterface
    private interface Converter<B, P> {
        P convert(B value) throws CommandSyntaxException;
    }

    private static final class NativeWrapper<B, P> implements ArgumentType<P> {

        private final ArgumentType<B> base;
        private final Converter<B, P> converter;

        NativeWrapper(ArgumentType<B> base, Converter<B, P> converter) {
            this.base = base;
            this.converter = converter;
        }

        @Override
        public P parse(StringReader reader) throws CommandSyntaxException {
            return this.converter.convert(this.base.parse(reader));
        }

        @Override
        public <S> P parse(StringReader reader, S source) throws CommandSyntaxException {
            Object nmsSource = source instanceof CommandSourceStack paper
                    ? PaperBrigadierCommandSource.vanilla(paper)
                    : source;
            return this.converter.convert(this.base.parse(reader, nmsSource));
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(
                CommandContext<S> context,
                SuggestionsBuilder builder
        ) {
            return this.base.listSuggestions(context, builder);
        }

        @Override
        public Collection<String> getExamples() {
            return this.base.getExamples();
        }
    }

    private record PaperSignedMessageResolver(MessageArgument.Message message) implements SignedMessageResolver {

        @Override
        public String content() {
            return this.message.text();
        }

        @Override
        public CompletableFuture<SignedMessage> resolveSignedMessage(
                String argumentName,
                CommandContext<CommandSourceStack> context
        ) throws CommandSyntaxException {
            var vanilla = this.message.toComponent(PaperBrigadierCommandSource.vanilla(context.getSource()), true);
            return CompletableFuture.completedFuture(SignedMessage.system(null, PaperAdventure.toAdventure(vanilla)));
        }
    }
}
