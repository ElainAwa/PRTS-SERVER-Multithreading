/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.CompressionEncoder;
import net.minecraft.network.VarInt;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;
import java.util.zip.Deflater;

/** Uses fast zlib compression and zero-copy ByteBuffer input/output in CompressionEncoder when
 * chunk-parallel fast path is enabled, eliminating per-packet heap copies on Netty IO threads. */
@Mixin(CompressionEncoder.class)
public abstract class PrtsCompressionFastMixin {

    @Unique
    private static final int PRTS_MAX_PACKET_BYTES = 8388608;

    @Unique
    private static final int PRTS_MAX_RETAINED_SCRATCH = 262144;

    @Shadow
    @Final
    private byte[] encodeBuf;

    @Shadow
    @Final
    private Deflater deflater;

    @Shadow
    private int threshold;

    @Unique
    private int prts$configuredLevel = Deflater.DEFAULT_COMPRESSION;

    @Unique
    private byte[] prts$inputScratch;

    @Inject(method = "encode(Lio/netty/channel/ChannelHandlerContext;Lio/netty/buffer/ByteBuf;Lio/netty/buffer/ByteBuf;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$encodeFast(ChannelHandlerContext ctx, ByteBuf in, ByteBuf out, CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        int readable = in.readableBytes();
        if (readable > PRTS_MAX_PACKET_BYTES) {
            return;
        }
        if (readable < this.threshold) {
            VarInt.write(out, 0);
            out.writeBytes(in);
            ci.cancel();
            return;
        }
        if (this.prts$configuredLevel != Deflater.BEST_SPEED) {
            this.deflater.setLevel(Deflater.BEST_SPEED);
            this.prts$configuredLevel = Deflater.BEST_SPEED;
        }
        VarInt.write(out, readable);
        try {
            boolean directInput = in.nioBufferCount() == 1;
            if (directInput) {
                ByteBuffer src = in.nioBuffer();
                this.deflater.setInput(src);
            } else {
                byte[] scratch = this.prts$acquireScratch(readable);
                in.readBytes(scratch, 0, readable);
                this.deflater.setInput(scratch, 0, readable);
            }
            this.deflater.finish();
            while (!this.deflater.finished()) {
                if (out.writableBytes() < 4096) {
                    out.ensureWritable(8192);
                }
                if (out.nioBufferCount() == 1 && (out.isDirect() || out.hasArray())) {
                    int writerIdx = out.writerIndex();
                    int writable = out.writableBytes();
                    ByteBuffer dst = out.nioBuffer(writerIdx, writable);
                    int written = this.deflater.deflate(dst);
                    if (written > 0) {
                        out.writerIndex(writerIdx + written);
                    } else if (!this.deflater.finished()) {
                        out.ensureWritable(Math.max(8192, writable * 2));
                    }
                } else {
                    int written = this.deflater.deflate(this.encodeBuf);
                    if (written > 0) {
                        out.writeBytes(this.encodeBuf, 0, written);
                    }
                }
            }
            if (directInput) {
                in.readerIndex(in.writerIndex());
            }
        } finally {
            this.deflater.reset();
        }
        ci.cancel();
    }

    @Unique
    private byte[] prts$acquireScratch(int needed) {
        byte[] buf = this.prts$inputScratch;
        if (buf == null || buf.length < needed) {
            int alloc = needed <= PRTS_MAX_RETAINED_SCRATCH
                ? Math.min(PRTS_MAX_RETAINED_SCRATCH, Math.max(8192, Integer.highestOneBit(needed - 1) << 1))
                : needed;
            buf = new byte[alloc];
            if (alloc <= PRTS_MAX_RETAINED_SCRATCH) {
                this.prts$inputScratch = buf;
            }
        }
        return buf;
    }
}
