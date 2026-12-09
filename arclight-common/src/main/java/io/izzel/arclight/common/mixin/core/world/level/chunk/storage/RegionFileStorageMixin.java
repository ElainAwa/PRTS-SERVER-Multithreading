package io.izzel.arclight.common.mixin.core.world.level.chunk.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.locks.ReentrantReadWriteLock;

@Mixin(RegionFileStorage.class)
public abstract class RegionFileStorageMixin
        implements ChunkParallelRuntime.RegionReader, SaveParallelRuntime.RegionWriter {

    // @formatter:off
    @Shadow protected abstract RegionFile getRegionFile(ChunkPos pos) throws IOException;
    @Shadow protected abstract void write(ChunkPos pos, CompoundTag compound) throws IOException;
    // @formatter:on

    @Unique
    private final Object prts$cacheLock = new Object();

    @Unique
    private final ReentrantReadWriteLock prts$ioLock = new ReentrantReadWriteLock();

    private RegionFile loadFile(ChunkPos pos, boolean existsOnly) throws IOException {
        Boolean previous = this.arclight$existOnly.get();
        this.arclight$existOnly.set(existsOnly);
        try {
            return getRegionFile(pos);
        } finally {
            this.arclight$existOnly.set(previous);
        }
    }

    // Per-thread existence-check flag so concurrent read/write/scan calls never race on one boolean.
    private final ThreadLocal<Boolean> arclight$existOnly = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @WrapMethod(method = "getRegionFile")
    private RegionFile prts$syncRegionCache(ChunkPos pos, Operation<RegionFile> original) throws IOException {
        synchronized (this.prts$cacheLock) {
            return original.call(pos);
        }
    }

    @WrapOperation(method = "getRegionFile",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/storage/RegionFile;close()V"))
    private void prts$deferEvictedRegionClose(RegionFile evicted, Operation<Void> original) {
        ((ChunkParallelRuntime.RegionFilePin) (Object) evicted).prts$requestClose();
    }

    @WrapMethod(method = "write")
    private void prts$guardWriteLifecycle(ChunkPos pos, CompoundTag compound, Operation<Void> original) throws IOException {
        this.prts$ioLock.readLock().lock();
        try {
            original.call(pos, compound);
        } finally {
            this.prts$ioLock.readLock().unlock();
        }
    }

    @WrapMethod(method = "close")
    private void prts$guardCloseLifecycle(Operation<Void> original) throws IOException {
        this.prts$ioLock.writeLock().lock();
        try {
            synchronized (this.prts$cacheLock) {
                original.call();
            }
        } finally {
            this.prts$ioLock.writeLock().unlock();
        }
    }

    @WrapMethod(method = "flush")
    private void prts$guardFlushLifecycle(Operation<Void> original) throws IOException {
        this.prts$ioLock.readLock().lock();
        try {
            synchronized (this.prts$cacheLock) {
                original.call();
            }
        } finally {
            this.prts$ioLock.readLock().unlock();
        }
    }

    @Override
    public Object prts$readConcurrent(Object chunkPosObj) throws IOException {
        ChunkPos pos = (ChunkPos) chunkPosObj;
        this.prts$ioLock.readLock().lock();
        try {
            RegionFile rf;
            synchronized (this.prts$cacheLock) {
                rf = this.loadFile(pos, true);
                if (rf == null || !((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$pin()) {
                    return null;
                }
            }
            DataInputStream input;
            try {
                input = rf.getChunkDataInputStream(pos);
            } finally {
                ((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$unpin();
            }
            if (input == null) {
                return null;
            }
            try (DataInputStream stream = input) {
                return NbtIo.read(stream);
            }
        } finally {
            this.prts$ioLock.readLock().unlock();
        }
    }

    @Override
    public void prts$writeConcurrent(Object chunkPosObj, Object compoundTagObj) throws IOException {
        ChunkPos pos = (ChunkPos) chunkPosObj;
        CompoundTag compound = (CompoundTag) compoundTagObj;
        this.write(pos, compound);
    }

    @Inject(method = "getRegionFile", cancellable = true, locals = LocalCapture.CAPTURE_FAILHARD,
        at = @At(value = "NEW", target = "(Lnet/minecraft/world/level/chunk/storage/RegionStorageInfo;Ljava/nio/file/Path;Ljava/nio/file/Path;Z)Lnet/minecraft/world/level/chunk/storage/RegionFile;"))
    private void arclight$retIfSearch(ChunkPos pos, CallbackInfoReturnable<RegionFile> cir, long l, RegionFile rf, Path path) {
        if (Boolean.TRUE.equals(this.arclight$existOnly.get()) && !Files.exists(path)) cir.setReturnValue(null);
    }

    @Inject(method = "read", at = @At("HEAD"))
    private void arclight$read(ChunkPos pos, CallbackInfoReturnable<CompoundTag> cir) {
        this.arclight$existOnly.set(Boolean.TRUE);
    }

    @Inject(method = "read", at = @At("RETURN"))
    private void arclight$readReturn(ChunkPos pos, CallbackInfoReturnable<CompoundTag> cir) {
        this.arclight$existOnly.set(Boolean.FALSE);
    }

    @Inject(method = "read", cancellable = true, locals = LocalCapture.CAPTURE_FAILHARD, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/storage/RegionFile;getChunkDataInputStream(Lnet/minecraft/world/level/ChunkPos;)Ljava/io/DataInputStream;"))
    private void arclight$retIfNotFound(ChunkPos pos, CallbackInfoReturnable<CompoundTag> cir, RegionFile rf) {
        if (rf == null) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "write", at = @At("HEAD"))
    private void arclight$write(ChunkPos pos, CompoundTag compound, CallbackInfo ci) {
        this.arclight$existOnly.set(Boolean.FALSE);
    }

    @Inject(method = "scanChunk", at = @At("HEAD"))
    private void arclight$scan(CallbackInfo ci) {
        this.arclight$existOnly.set(Boolean.TRUE);
    }

    @Inject(method = "scanChunk", at = @At("RETURN"))
    private void arclight$scanReturn(CallbackInfo ci) {
        this.arclight$existOnly.set(Boolean.FALSE);
    }

    @Inject(method = "scanChunk", cancellable = true, locals = LocalCapture.CAPTURE_FAILHARD, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/storage/RegionFile;getChunkDataInputStream(Lnet/minecraft/world/level/ChunkPos;)Ljava/io/DataInputStream;"))
    private void arclight$retIfNotFound(ChunkPos p_196957_, StreamTagVisitor p_196958_, CallbackInfo ci, RegionFile rf) {
        if (rf == null) {
            ci.cancel();
        }
    }
}
