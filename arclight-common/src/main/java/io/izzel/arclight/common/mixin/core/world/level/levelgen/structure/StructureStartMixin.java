package io.izzel.arclight.common.mixin.core.world.level.levelgen.structure;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.bridge.core.world.level.levelgen.structure.StructureStartBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataContainer;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataTypeRegistry;
import org.bukkit.craftbukkit.v.persistence.DirtyCraftPersistentDataContainer;
import org.bukkit.craftbukkit.v.util.CraftStructureTransformer;
import org.bukkit.craftbukkit.v.util.TransformerGeneratorAccess;
import org.bukkit.event.world.AsyncStructureGenerateEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureStart.class)
public class StructureStartMixin implements StructureStartBridge {

    @Shadow @Final private Structure structure;

    @Unique private static final ThreadLocal<TransformerGeneratorAccess> ARCLIGHT$TRANSFORMER = new ThreadLocal<>();
    @Unique private AsyncStructureGenerateEvent.Cause arclight$cause = AsyncStructureGenerateEvent.Cause.WORLD_GENERATION;

    @Override
    public void bridge$setGenerateCause(AsyncStructureGenerateEvent.Cause cause) {
        this.arclight$cause = cause;
    }

    // Avoid @Overwrite so vanilla placeInChunk LVT remains intact for LocalCapture mixins.
    @Inject(method = "placeInChunk", at = @At("HEAD"))
    private void arclight$clearStaleTransformer(CallbackInfo ci) {
        ARCLIGHT$TRANSFORMER.remove();
    }

    @WrapOperation(
        method = "placeInChunk",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/StructurePiece;postProcess(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/core/BlockPos;)V"))
    private void arclight$postProcessWithTransformer(StructurePiece piece, WorldGenLevel level,
                                                     StructureManager structureManager, ChunkGenerator generator,
                                                     RandomSource random, BoundingBox box, ChunkPos chunkPos,
                                                     BlockPos pos, Operation<Void> original) {
        TransformerGeneratorAccess transformerAccess = ARCLIGHT$TRANSFORMER.get();
        if (transformerAccess == null) {
            transformerAccess = new TransformerGeneratorAccess();
            transformerAccess.setHandle(level);
            transformerAccess.setStructureTransformer(
                new CraftStructureTransformer(this.arclight$cause, level, structureManager, this.structure, box, chunkPos));
            ARCLIGHT$TRANSFORMER.set(transformerAccess);
        }
        original.call(piece, transformerAccess, structureManager, generator, random, box, chunkPos, pos);
    }

    @Inject(
        method = "placeInChunk",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/Structure;afterPlace(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/levelgen/structure/pieces/PiecesContainer;)V"))
    private void arclight$discardTransformer(CallbackInfo ci) {
        TransformerGeneratorAccess transformerAccess = ARCLIGHT$TRANSFORMER.get();
        if (transformerAccess != null) {
            ARCLIGHT$TRANSFORMER.remove();
            transformerAccess.getStructureTransformer().discard();
        }
    }

    private static final CraftPersistentDataTypeRegistry DATA_TYPE_REGISTRY = new CraftPersistentDataTypeRegistry();
    public DirtyCraftPersistentDataContainer persistentDataContainer = new DirtyCraftPersistentDataContainer(DATA_TYPE_REGISTRY);

    @Override
    public CraftPersistentDataContainer bridge$getPersistentDataContainer() {
        return persistentDataContainer;
    }

    @Inject(method = "createTag", at = @At("RETURN"))
    private void arclight$writeBukkitContainer(StructurePieceSerializationContext structurePieceSerializationContext, ChunkPos chunkPos, CallbackInfoReturnable<CompoundTag> cir) {
        var tag = cir.getReturnValue();
        if (tag != null) {
            if (!persistentDataContainer.isEmpty()) {
                tag.put("StructureBukkitValues", persistentDataContainer.toTagCompound());
            }
        }
    }

    @Inject(method = "loadStaticStart", at = @At("RETURN"))
    private static void arclight$readBukkitContainer(StructurePieceSerializationContext structurePieceSerializationContext, CompoundTag compoundTag, long l, CallbackInfoReturnable<StructureStart> cir) {
        var structureStart = cir.getReturnValue();
        if (structureStart != null) {
            var nbt = compoundTag.get("StructureBukkitValues");
            if (nbt instanceof CompoundTag tag) {
                ((StructureStartBridge) (Object) structureStart).bridge$getPersistentDataContainer().putAll(tag);
            }
        }
    }
}
