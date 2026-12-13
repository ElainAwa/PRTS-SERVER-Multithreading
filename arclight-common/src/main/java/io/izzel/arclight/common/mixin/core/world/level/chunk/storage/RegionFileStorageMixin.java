package io.izzel.arclight.common.mixin.core.world.level.chunk.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.nbt.IntTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Final;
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
import java.util.BitSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Predicate;

@Mixin(RegionFileStorage.class)
public abstract class RegionFileStorageMixin
        implements ChunkParallelRuntime.RegionReader, ChunkParallelRuntime.RegionScanner, SaveParallelRuntime.RegionWriter {

    // @formatter:off
    @Shadow @Final private Path folder;
    @Shadow protected abstract RegionFile getRegionFile(ChunkPos pos) throws IOException;
    @Shadow protected abstract void write(ChunkPos pos, CompoundTag compound) throws IOException;
    // @formatter:on

    @Unique
    private static final int PRTS_REGION_STRIPES = 64;

    @Unique
    private final Object prts$cacheLock = new Object();

    @Unique
    private final ReentrantReadWriteLock prts$ioLock = new ReentrantReadWriteLock();

    @Unique
    private final ConcurrentHashMap<Long, RegionFile> prts$openRegions = new ConcurrentHashMap<>();

    @Unique
    private final Set<Long> prts$absentRegions = ConcurrentHashMap.newKeySet();

    @Unique
    private final Set<Long> prts$modernOnlyRegions = ConcurrentHashMap.newKeySet();

    @Unique
    private static boolean prts$isModernChunkTag(CompoundTag tag) {
        if (tag == null) {
            return true;
        }
        return tag.contains("DataVersion", 99)
            && tag.getInt("DataVersion") >= 3441
            && !tag.contains("blending_data", 10);
    }

    @Unique
    private final Object[] prts$regionStripes = prts$createStripes();

    @Unique
    private static Object[] prts$createStripes() {
        Object[] stripes = new Object[PRTS_REGION_STRIPES];
        for (int i = 0; i < PRTS_REGION_STRIPES; i++) {
            stripes[i] = new Object();
        }
        return stripes;
    }

    @Unique
    private static int prts$stripeIndex(int regionX, int regionZ) {
        return ((regionX * 31) ^ regionZ) & (PRTS_REGION_STRIPES - 1);
    }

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
        int rx = pos.getRegionX();
        int rz = pos.getRegionZ();
        long regionKey = ChunkPos.asLong(rx, rz);
        boolean existOnly = Boolean.TRUE.equals(this.arclight$existOnly.get());
        if (existOnly) {
            if (this.prts$absentRegions.contains(regionKey)) {
                return null;
            }
            RegionFile cached = this.prts$openRegions.get(regionKey);
            if (cached != null) {
                return cached;
            }
        }
        synchronized (this.prts$cacheLock) {
            RegionFile rf = original.call(pos);
            if (rf != null) {
                this.prts$absentRegions.remove(regionKey);
                this.prts$openRegions.put(regionKey, rf);
            } else if (existOnly) {
                this.prts$absentRegions.add(regionKey);
            }
            return rf;
        }
    }

    @WrapOperation(method = "getRegionFile",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/storage/RegionFile;close()V"))
    private void prts$deferEvictedRegionClose(RegionFile evicted, Operation<Void> original) {
        this.prts$openRegions.values().removeIf(candidate -> candidate == evicted);
        ((ChunkParallelRuntime.RegionFilePin) (Object) evicted).prts$requestClose();
    }

    @WrapMethod(method = "write")
    private void prts$guardWriteLifecycle(ChunkPos pos, CompoundTag compound, Operation<Void> original) throws IOException {
        int rx = pos.getRegionX();
        int rz = pos.getRegionZ();
        long regionKey = ChunkPos.asLong(rx, rz);
        boolean modern = prts$isModernChunkTag(compound);
        if (!modern) {
            this.prts$modernOnlyRegions.remove(regionKey);
        }
        this.prts$ioLock.readLock().lock();
        try {
            if (!this.prts$openRegions.containsKey(regionKey)) {
                synchronized (this.prts$regionStripes[prts$stripeIndex(rx, rz)]) {
                    boolean wasAbsent = this.prts$absentRegions.remove(regionKey);
                    if (!wasAbsent && modern && !this.prts$openRegions.containsKey(regionKey)) {
                        wasAbsent = !Files.exists(this.folder.resolve("r." + rx + "." + rz + ".mca"));
                    }
                    original.call(pos, compound);
                    if (wasAbsent && modern) {
                        this.prts$modernOnlyRegions.add(regionKey);
                    }
                    return;
                }
            }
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
                this.prts$openRegions.clear();
                this.prts$absentRegions.clear();
                this.prts$modernOnlyRegions.clear();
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

    @Unique
    private static CompoundTag prts$readPinned(RegionFile rf, ChunkPos pos) throws IOException {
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
    }

    @Override
    public Object prts$readConcurrent(Object chunkPosObj) throws IOException {
        ChunkPos pos = (ChunkPos) chunkPosObj;
        int rx = pos.getRegionX();
        int rz = pos.getRegionZ();
        long regionKey = ChunkPos.asLong(rx, rz);
        this.prts$ioLock.readLock().lock();
        try {
            if (this.prts$absentRegions.contains(regionKey)) {
                return null;
            }
            RegionFile rf = this.prts$openRegions.get(regionKey);
            if (rf != null && ((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$pin()) {
                return prts$readPinned(rf, pos);
            }
            synchronized (this.prts$regionStripes[prts$stripeIndex(rx, rz)]) {
                if (this.prts$absentRegions.contains(regionKey)) {
                    return null;
                }
                rf = this.prts$openRegions.get(regionKey);
                if (rf == null || !((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$pin()) {
                    Path regionPath = this.folder.resolve("r." + rx + "." + rz + ".mca");
                    if (!Files.exists(regionPath)) {
                        this.prts$absentRegions.add(regionKey);
                        return null;
                    }
                    synchronized (this.prts$cacheLock) {
                        rf = this.loadFile(pos, true);
                        if (rf == null) {
                            this.prts$absentRegions.add(regionKey);
                            return null;
                        }
                        this.prts$absentRegions.remove(regionKey);
                        this.prts$openRegions.put(regionKey, rf);
                        if (!((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$pin()) {
                            return null;
                        }
                    }
                }
            }
            return prts$readPinned(rf, pos);
        } finally {
            this.prts$ioLock.readLock().unlock();
        }
    }

    @Override
    public boolean prts$regionExistsFast(int regionX, int regionZ) {
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        if (this.prts$absentRegions.contains(regionKey)) {
            return false;
        }
        if (this.prts$openRegions.containsKey(regionKey)) {
            return true;
        }
        this.prts$ioLock.readLock().lock();
        try {
            if (this.prts$absentRegions.contains(regionKey)) {
                return false;
            }
            if (this.prts$openRegions.containsKey(regionKey)) {
                return true;
            }
            synchronized (this.prts$regionStripes[prts$stripeIndex(regionX, regionZ)]) {
                if (this.prts$absentRegions.contains(regionKey)) {
                    return false;
                }
                if (this.prts$openRegions.containsKey(regionKey)) {
                    return true;
                }
                Path regionPath = this.folder.resolve("r." + regionX + "." + regionZ + ".mca");
                if (!Files.exists(regionPath)) {
                    this.prts$absentRegions.add(regionKey);
                    return false;
                }
                return true;
            }
        } finally {
            this.prts$ioLock.readLock().unlock();
        }
    }

    @Override
    public boolean prts$isKnownModernRegion(int regionX, int regionZ) {
        return this.prts$modernOnlyRegions.contains(ChunkPos.asLong(regionX, regionZ));
    }

    @Override
    public BitSet prts$scanOldChunksInRegion(int regionX, int regionZ, Predicate<Object> isOldChunk) throws IOException {
        BitSet bitSet = new BitSet();
        long regionKey = ChunkPos.asLong(regionX, regionZ);
        if (this.prts$modernOnlyRegions.contains(regionKey)) {
            return bitSet;
        }
        this.prts$ioLock.readLock().lock();
        RegionFile rf = null;
        try {
            if (this.prts$absentRegions.contains(regionKey)) {
                return bitSet;
            }
            rf = this.prts$openRegions.get(regionKey);
            if (rf == null || !((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$pin()) {
                rf = null;
                synchronized (this.prts$regionStripes[prts$stripeIndex(regionX, regionZ)]) {
                    if (this.prts$absentRegions.contains(regionKey)) {
                        return bitSet;
                    }
                    RegionFile candidate = this.prts$openRegions.get(regionKey);
                    if (candidate != null && ((ChunkParallelRuntime.RegionFilePin) (Object) candidate).prts$pin()) {
                        rf = candidate;
                    } else {
                        Path regionPath = this.folder.resolve("r." + regionX + "." + regionZ + ".mca");
                        if (!Files.exists(regionPath)) {
                            this.prts$absentRegions.add(regionKey);
                            return bitSet;
                        }
                        ChunkPos origin = ChunkPos.minFromRegion(regionX, regionZ);
                        synchronized (this.prts$cacheLock) {
                            candidate = this.loadFile(origin, true);
                            if (candidate == null) {
                                this.prts$absentRegions.add(regionKey);
                                return bitSet;
                            }
                            this.prts$absentRegions.remove(regionKey);
                            this.prts$openRegions.put(regionKey, candidate);
                            if (((ChunkParallelRuntime.RegionFilePin) (Object) candidate).prts$pin()) {
                                rf = candidate;
                            }
                        }
                    }
                }
            }
            if (rf == null) {
                return bitSet;
            }
            int baseX = regionX << 5;
            int baseZ = regionZ << 5;
            for (int lz = 0; lz < 32; lz++) {
                for (int lx = 0; lx < 32; lx++) {
                    ChunkPos chunkPos = new ChunkPos(baseX + lx, baseZ + lz);
                    if (!rf.hasChunk(chunkPos)) {
                        continue;
                    }
                    DataInputStream input = rf.getChunkDataInputStream(chunkPos);
                    if (input == null) {
                        continue;
                    }
                    CollectFields collector = new CollectFields(
                        new FieldSelector(IntTag.TYPE, "DataVersion"),
                        new FieldSelector(CompoundTag.TYPE, "blending_data"));
                    try (DataInputStream stream = input) {
                        NbtIo.parse(stream, collector, NbtAccounter.unlimitedHeap());
                    } catch (Exception ignored) {
                        continue;
                    }
                    Tag parsed = collector.getResult();
                    if (parsed instanceof CompoundTag tag && isOldChunk.test(tag)) {
                        bitSet.set(lz * 32 + lx);
                    }
                }
            }
            if (bitSet.isEmpty()) {
                this.prts$modernOnlyRegions.add(regionKey);
            }
            return bitSet;
        } finally {
            if (rf != null) {
                ((ChunkParallelRuntime.RegionFilePin) (Object) rf).prts$unpin();
            }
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
