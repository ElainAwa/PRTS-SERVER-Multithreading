/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.save;

import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/** The single writer of one region file: writes of one region are serialized, an encoding whose
 * target revision is older than the written one is refused without touching the file, the same
 * revision is an idempotent no-op, and a short write, disk-full or I/O failure keeps its unfinished
 * obligation instead of moving the written revision. */
public final class RegionSingleWriter {

    /** What one write request did. */
    public enum Outcome {
        WRITTEN,
        STALE_REVISION,
        IDEMPOTENT,
        FAILED
    }

    /** Why one write failed; a failure never advances the written revision. */
    public enum Failure {
        NONE,
        SHORT_WRITE,
        DISK_FULL,
        IO_ERROR
    }

    /** Preserve the original I/O exception for the caller's completion stage. */
    public record Result(Outcome outcome, long targetRevision, long writtenRevision, Failure failure,
                         IOException cause) {
        public Result(Outcome outcome, long targetRevision, long writtenRevision, Failure failure) {
            this(outcome, targetRevision, writtenRevision, failure, null);
        }
    }

    /** One encoding write; a short write is a failure the writer keeps as an obligation. */
    @FunctionalInterface
    public interface Write {

        void write() throws IOException;
    }

    /** A write that lost bytes instead of failing the whole call. */
    public static final class ShortWriteException extends IOException {

        public ShortWriteException(String message) {
            super(message);
        }
    }

    private static final int REGIONS_CAP = 16_384;
    private static final int REGIONS_TARGET = 8_192;

    private static final class Region {

        private volatile long writtenRevision = -1L;
        private long written;
        private int inFlight;
        private volatile boolean failedObligation;
    }

    private final Map<String, Region> regions = new LinkedHashMap<>();
    private final LongAdder staleRejected = new LongAdder();
    private final LongAdder idempotent = new LongAdder();
    private final LongAdder shortWrites = new LongAdder();
    private final LongAdder diskFull = new LongAdder();
    private final LongAdder ioErrors = new LongAdder();
    private final AtomicInteger activeWriters = new AtomicInteger();
    private final AtomicInteger maxActiveWriters = new AtomicInteger();

    /** One serialized write of one region file under one target revision. */
    public Result write(String regionFile, long targetRevision, Write write) {
        Objects.requireNonNull(regionFile, "regionFile");
        Objects.requireNonNull(write, "write");
        if (targetRevision < 0L) {
            throw new IllegalArgumentException("a target revision cannot be negative");
        }
        Region region;
        synchronized (regions) {
            region = regions.computeIfAbsent(regionFile, key -> new Region());
            region.inFlight++;
        }
        try {
            synchronized (region) {
                if (targetRevision < region.writtenRevision) {
                    staleRejected.increment();
                    return new Result(Outcome.STALE_REVISION, targetRevision, region.writtenRevision,
                        Failure.NONE);
                }
                if (targetRevision == region.writtenRevision) {
                    idempotent.increment();
                    return new Result(Outcome.IDEMPOTENT, targetRevision, region.writtenRevision,
                        Failure.NONE);
                }
                int active = activeWriters.incrementAndGet();
                maxActiveWriters.accumulateAndGet(active, Math::max);
                try {
                    write.write();
                } catch (IOException io) {
                    region.failedObligation = true;
                    SaveWatermarkLedger.Failure reason = SaveParallelRuntime.classifyFailure(io);
                    if (reason == SaveWatermarkLedger.Failure.SHORT_WRITE) {
                        shortWrites.increment();
                        return new Result(Outcome.FAILED, targetRevision, region.writtenRevision,
                            Failure.SHORT_WRITE, io);
                    }
                    if (reason == SaveWatermarkLedger.Failure.DISK_FULL) {
                        diskFull.increment();
                        return new Result(Outcome.FAILED, targetRevision, region.writtenRevision,
                            Failure.DISK_FULL, io);
                    }
                    ioErrors.increment();
                    return new Result(Outcome.FAILED, targetRevision, region.writtenRevision,
                        Failure.IO_ERROR, io);
                } finally {
                    activeWriters.decrementAndGet();
                }
                region.writtenRevision = targetRevision;
                region.failedObligation = false;
                region.written++;
                return new Result(Outcome.WRITTEN, targetRevision, region.writtenRevision,
                    Failure.NONE);
            }
        } finally {
            synchronized (regions) {
                region.inFlight--;
                if (regions.size() > REGIONS_CAP) {
                    evictIdleRegionsLocked();
                }
            }
        }
    }

    private void evictIdleRegionsLocked() {
        Iterator<Map.Entry<String, Region>> it = regions.entrySet().iterator();
        while (it.hasNext() && regions.size() > REGIONS_TARGET) {
            Region candidate = it.next().getValue();
            if (candidate.inFlight == 0 && !candidate.failedObligation) {
                it.remove();
            }
        }
    }

    public long writtenRevision(String regionFile) {
        synchronized (regions) {
            Region region = regions.get(regionFile);
            return region == null ? -1L : region.writtenRevision;
        }
    }

    /** Current number of retained per-region state entries. */
    public int trackedRegionCount() {
        synchronized (regions) {
            return regions.size();
        }
    }

    public long staleRejected() {
        return staleRejected.sum();
    }

    public long idempotent() {
        return idempotent.sum();
    }

    public long shortWrites() {
        return shortWrites.sum();
    }

    public long diskFull() {
        return diskFull.sum();
    }

    public long ioErrors() {
        return ioErrors.sum();
    }

    public int maxActiveWriters() {
        return maxActiveWriters.get();
    }
}
