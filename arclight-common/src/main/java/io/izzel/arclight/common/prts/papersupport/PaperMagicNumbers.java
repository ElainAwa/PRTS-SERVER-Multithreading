/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.papermc.paper.inventory.tooltip.TooltipContext;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.flattener.ComponentFlattener;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.TooltipFlag;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.attribute.Attributable;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.CraftStatistic;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.attribute.CraftAttributeMap;
import org.bukkit.craftbukkit.v.command.VanillaCommandWrapper;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftEntityType;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.ApiVersion;
import org.bukkit.craftbukkit.v.util.CraftMagicNumbers;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Function;

public final class PaperMagicNumbers {

    private static Method nextEntityId;

    private PaperMagicNumbers() {
    }

    public static GsonComponentSerializer colorDownsamplingGsonComponentSerializer() {
        return GsonComponentSerializer.colorDownsamplingGson();
    }

    public static ComponentFlattener componentFlattener() {
        return ComponentFlattener.basic();
    }

    public static List<Component> computeTooltipLines(
            ItemStack itemStack,
            TooltipContext tooltipContext,
            Player player
    ) {
        Preconditions.checkArgument(tooltipContext != null, "tooltipContext cannot be null");
        TooltipFlag.Default flag = tooltipContext.isAdvanced() ? TooltipFlag.ADVANCED : TooltipFlag.NORMAL;
        if (tooltipContext.isCreative()) {
            flag = flag.asCreative();
        }
        MinecraftServer server = minecraft();
        Item.TooltipContext context = player == null
            ? Item.TooltipContext.of(server.registryAccess())
            : Item.TooltipContext.of(((CraftPlayer) player).getHandle().level().registryAccess());
        List<net.minecraft.network.chat.Component> lines = CraftItemStack.asNMSCopy(itemStack).getTooltipLines(
            context,
            player == null ? null : ((CraftPlayer) player).getHandle(),
            flag
        );
        return lines.stream().map(PaperAdventure::toAdventure).toList();
    }

    public static Entity deserializeEntity(byte[] data, World world, boolean preserveUUID) {
        Preconditions.checkNotNull(data, "null cannot be deserialized");
        Preconditions.checkArgument(data.length > 0, "Cannot deserialize empty data");
        CompoundTag compound = convert(deserialize(data), References.ENTITY);
        if (!preserveUUID) {
            compound.remove("UUID");
        }
        net.minecraft.world.entity.Entity nms = EntityType.loadEntityRecursive(
            compound,
            ((CraftWorld) world).getHandle(),
            Function.identity()
        );
        if (nms == null) {
            throw new IllegalArgumentException("An ID was not found for the data. Did you downgrade?");
        }
        return ((EntityBridge) nms).bridge$getBukkitEntity();
    }

    public static ItemStack deserializeItem(byte[] data) {
        Preconditions.checkNotNull(data, "null cannot be deserialized");
        Preconditions.checkArgument(data.length > 0, "cannot deserialize nothing");
        CompoundTag compound = convert(deserialize(data), References.ITEM_STACK);
        return CraftItemStack.asCraftMirror(
            net.minecraft.world.item.ItemStack.parse(minecraft().registryAccess(), compound).orElseThrow()
        );
    }

    public static ItemStack deserializeItemFromJson(JsonObject data) {
        Preconditions.checkNotNull(data, "null cannot be deserialized");
        int dataVersion = data.get("DataVersion").getAsInt();
        JsonObject converted = (JsonObject) DataFixers.getDataFixer().update(
            References.ITEM_STACK,
            new Dynamic<>(JsonOps.INSTANCE, data),
            dataVersion,
            CraftMagicNumbers.INSTANCE.getDataVersion()
        ).getValue();
        var ops = minecraft().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        return CraftItemStack.asCraftMirror(
            net.minecraft.world.item.ItemStack.CODEC.parse(ops, converted).getOrThrow(IllegalArgumentException::new)
        );
    }

    public static NamespacedKey getBiomeKey(org.bukkit.RegionAccessor accessor, int x, int y, int z) {
        return accessor.getBiome(x, y, z).getKey();
    }

    public static Attributable getDefaultEntityAttributes(NamespacedKey key) {
        Preconditions.checkArgument(hasDefaultEntityAttributes(key), key + " doesn't have default attributes");
        @SuppressWarnings("unchecked")
        EntityType<? extends LivingEntity> type = (EntityType<? extends LivingEntity>) BuiltInRegistries.ENTITY_TYPE
            .get(CraftNamespacedKey.toMinecraft(key));
        return new CraftAttributeMap(new AttributeMap(DefaultAttributes.getSupplier(type)));
    }

    public static String getMainLevelName() {
        return ((DedicatedServer) minecraft()).getProperties().levelName;
    }

    public static int getProtocolVersion() {
        return SharedConstants.getCurrentVersion().getProtocolVersion();
    }

    public static Color getSpawnEggLayerColor(org.bukkit.entity.EntityType entityType, int layer) {
        SpawnEggItem egg = SpawnEggItem.byId(CraftEntityType.bukkitToMinecraft(entityType));
        if (egg != null) {
            throw new UnsupportedOperationException();
        }
        return null;
    }

    public static io.papermc.paper.registry.tag.Tag getTag(io.papermc.paper.registry.tag.TagKey tag) {
        var registry = io.papermc.paper.registry.RegistryAccess.registryAccess().getRegistry(tag.registryKey());
        return registry.getTag(tag);
    }

    public static String getStatisticCriteriaKey(Statistic statistic) {
        if (statistic.getType() != Statistic.Type.UNTYPED) {
            return "minecraft.custom:minecraft." + statistic.getKey().getKey();
        }
        return CraftStatistic.getNMSStatistic(statistic).getName();
    }

    public static GsonComponentSerializer gsonComponentSerializer() {
        return GsonComponentSerializer.gson();
    }

    public static boolean hasDefaultEntityAttributes(NamespacedKey key) {
        return DefaultAttributes.hasSupplier(BuiltInRegistries.ENTITY_TYPE.get(CraftNamespacedKey.toMinecraft(key)));
    }

    public static boolean isSupportedApiVersion(String apiVersion) {
        if (apiVersion == null) {
            return false;
        }
        ApiVersion toCheck = ApiVersion.getOrCreateVersion(apiVersion);
        ApiVersion minimum = ((CraftServer) Bukkit.getServer()).minimumAPI;
        return !toCheck.isNewerThan(ApiVersion.CURRENT) && !toCheck.isOlderThan(minimum);
    }

    public static boolean isValidRepairItemStack(ItemStack itemToBeRepaired, ItemStack repairMaterial) {
        if (!itemToBeRepaired.getType().isItem() || !repairMaterial.getType().isItem()) {
            return false;
        }
        net.minecraft.world.item.ItemStack item = CraftItemStack.asNMSCopy(itemToBeRepaired);
        return item.getItem().isValidRepairItem(item, CraftItemStack.asNMSCopy(repairMaterial));
    }

    public static LegacyComponentSerializer legacyComponentSerializer() {
        return LegacyComponentSerializer.legacySection();
    }

    public static int nextEntityId() {
        try {
            if (nextEntityId == null) {
                // Mixin-added static methods are not visible to javac, and a merged static method stays private.
                nextEntityId = net.minecraft.world.entity.Entity.class.getDeclaredMethod("arclight$nextEntityId");
                nextEntityId.setAccessible(true);
            }
            return (Integer) nextEntityId.invoke(null);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Entity id counter is unavailable", ex);
        }
    }

    public static PlainComponentSerializer plainComponentSerializer() {
        return PlainComponentSerializer.plain();
    }

    public static PlainTextComponentSerializer plainTextSerializer() {
        return PlainTextComponentSerializer.plainText();
    }

    public static Component resolveWithContext(
            Component component,
            CommandSender context,
            Entity scoreboardSubject,
            boolean bypassPermissions
    ) throws IOException {
        CommandSourceStack source = context == null ? null : VanillaCommandWrapper.getListener(context);
        if (source != null && bypassPermissions) {
            source = source.withPermission(4);
        }
        net.minecraft.world.entity.Entity subject = scoreboardSubject == null
            ? null
            : ((CraftEntity) scoreboardSubject).getHandle();
        try {
            return PaperAdventure.toAdventure(ComponentUtils.updateForEntity(
                source,
                PaperAdventure.toVanilla(component),
                subject,
                0
            ));
        } catch (CommandSyntaxException ex) {
            throw new IOException(ex);
        }
    }

    public static byte[] serializeEntity(Entity entity) {
        Preconditions.checkNotNull(entity, "null cannot be serialized");
        Preconditions.checkArgument(entity instanceof CraftEntity, "Only CraftEntities can be serialized");
        CompoundTag compound = new CompoundTag();
        if (!((CraftEntity) entity).getHandle().saveAsPassenger(compound)) {
            throw new IllegalArgumentException("Couldn't serialize entity");
        }
        return serialize(compound);
    }

    public static byte[] serializeItem(ItemStack item) {
        Preconditions.checkNotNull(item, "null cannot be serialized");
        Preconditions.checkArgument(item.getType() != org.bukkit.Material.AIR, "air cannot be serialized");
        return serialize((CompoundTag) CraftItemStack.asNMSCopy(item).save(minecraft().registryAccess()));
    }

    public static JsonObject serializeItemAsJson(ItemStack itemStack) {
        Preconditions.checkNotNull(itemStack, "Cannot serialize empty ItemStack");
        Preconditions.checkArgument(!itemStack.isEmpty(), "Cannot serialize empty ItemStack");
        var ops = minecraft().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonObject item = net.minecraft.world.item.ItemStack.CODEC
            .encodeStart(ops, CraftItemStack.asNMSCopy(itemStack))
            .getOrThrow()
            .getAsJsonObject();
        item.addProperty("DataVersion", CraftMagicNumbers.INSTANCE.getDataVersion());
        return item;
    }

    public static void setBiomeKey(org.bukkit.RegionAccessor accessor, int x, int y, int z, NamespacedKey biomeKey) {
        accessor.setBiome(x, y, z, Registry.BIOME.getOrThrow(biomeKey));
    }

    private static MinecraftServer minecraft() {
        return ((CraftServer) Bukkit.getServer()).getServer();
    }

    public static com.destroystokyo.paper.util.VersionFetcher getVersionFetcher() {
        return new com.destroystokyo.paper.util.VersionFetcher() {
            @Override
            public long getCacheTime() {
                return -1L;
            }

            @Override
            public Component getVersionMessage(String serverVersion) {
                return Component.text("Running PRTS Server (" + serverVersion + ")");
            }
        };
    }

    private static CompoundTag convert(CompoundTag compound, com.mojang.datafixers.DSL.TypeReference type) {
        int dataVersion = compound.getInt("DataVersion");
        int current = CraftMagicNumbers.INSTANCE.getDataVersion();
        if (dataVersion == current) {
            return compound;
        }
        return (CompoundTag) DataFixers.getDataFixer()
            .update(type, new Dynamic<>(NbtOps.INSTANCE, compound), dataVersion, current)
            .getValue();
    }

    private static byte[] serialize(CompoundTag compound) {
        compound.putInt("DataVersion", CraftMagicNumbers.INSTANCE.getDataVersion());
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try {
            NbtIo.writeCompressed(compound, outputStream);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
        return outputStream.toByteArray();
    }

    private static CompoundTag deserialize(byte[] data) {
        try {
            CompoundTag compound = NbtIo.readCompressed(new ByteArrayInputStream(data), NbtAccounter.unlimitedHeap());
            int dataVersion = compound.getInt("DataVersion");
            Preconditions.checkArgument(
                dataVersion <= CraftMagicNumbers.INSTANCE.getDataVersion(),
                "Newer version! Server downgrades are not supported!"
            );
            return compound;
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }
}
