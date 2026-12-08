package io.izzel.arclight.common.mixin.core.world.level.chunk.storage;

import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import net.minecraft.world.level.chunk.storage.RegionFile;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.atomic.AtomicInteger;

@Mixin(RegionFile.class)
public abstract class RegionFileMixin implements ChunkParallelRuntime.RegionFilePin {

    // @formatter:off
    @Shadow private static int getSectorNumber(int i) { return 0; }
    @Shadow @Final private FileChannel file;
    @Shadow public abstract void close() throws IOException;
    // @formatter:on

    @Unique
    private final AtomicInteger prts$activeOps = new AtomicInteger();

    @Unique
    private volatile boolean prts$closeRequested;

    @Override
    public boolean prts$pin() {
        if (this.prts$closeRequested) {
            return false;
        }
        this.prts$activeOps.incrementAndGet();
        if (this.prts$closeRequested) {
            this.prts$unpin();
            return false;
        }
        return true;
    }

    @Override
    public void prts$unpin() {
        if (this.prts$activeOps.decrementAndGet() == 0 && this.prts$closeRequested) {
            this.prts$closeQuietly();
        }
    }

    @Override
    public void prts$requestClose() {
        this.prts$closeRequested = true;
        if (this.prts$activeOps.get() == 0) {
            this.prts$closeQuietly();
        }
    }

    @Unique
    private synchronized void prts$closeQuietly() {
        if (!this.file.isOpen()) {
            return;
        }
        try {
            this.close();
        } catch (IOException ignored) {
            // Deferred close after LRU eviction: file channel is already released or unrecoverable.
        }
    }

    @Decorate(method = "<init>(Lnet/minecraft/world/level/chunk/storage/RegionStorageInfo;Ljava/nio/file/Path;Ljava/nio/file/Path;Lnet/minecraft/world/level/chunk/storage/RegionFileVersion;Z)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/storage/RegionFile;getNumSectors(I)I"))
    private int arclight$extendMaxLen(int i) throws Throwable {
        int len = (int) DecorationOps.callsite().invoke(i);
        if (len == 255) {
            // We're maxed out, so we need to read the proper length from the section
            ByteBuffer realLen = ByteBuffer.allocate(4);
            this.file.read(realLen, getSectorNumber(i) * 4096L);
            len = (realLen.getInt(0) + 4) / 4096 + 1;
        }
        return len;
    }

    @Decorate(method = "getChunkDataInputStream",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/storage/RegionFile;getNumSectors(I)I"))
    private int arclight$extendMaxLen2(int i) throws Throwable {
        int len = (int) DecorationOps.callsite().invoke(i);
        if (len == 255) {
            // We're maxed out, so we need to read the proper length from the section
            ByteBuffer realLen = ByteBuffer.allocate(4);
            this.file.read(realLen, getSectorNumber(i) * 4096L);
            len = (realLen.getInt(0) + 4) / 4096 + 1;
        }
        return len;
    }
}
