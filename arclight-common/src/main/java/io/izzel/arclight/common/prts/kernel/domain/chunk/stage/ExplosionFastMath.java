/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.stage;

/** Precomputed ray vectors and zero-allocation DDA traversal matching vanilla Explosion math bit-for-bit. */
public final class ExplosionFastMath {

    public static final int RAY_COUNT = 1352;
    public static final double[] RAY_STEP_X = new double[RAY_COUNT];
    public static final double[] RAY_STEP_Y = new double[RAY_COUNT];
    public static final double[] RAY_STEP_Z = new double[RAY_COUNT];

    static {
        int idx = 0;
        for (int j = 0; j < 16; j++) {
            for (int k = 0; k < 16; k++) {
                for (int l = 0; l < 16; l++) {
                    if (j == 0 || j == 15 || k == 0 || k == 15 || l == 0 || l == 15) {
                        double dx = (double) ((float) j / 15.0F * 2.0F - 1.0F);
                        double dy = (double) ((float) k / 15.0F * 2.0F - 1.0F);
                        double dz = (double) ((float) l / 15.0F * 2.0F - 1.0F);
                        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        dx /= len;
                        dy /= len;
                        dz /= len;
                        RAY_STEP_X[idx] = dx * (double) 0.3F;
                        RAY_STEP_Y[idx] = dy * (double) 0.3F;
                        RAY_STEP_Z[idx] = dz * (double) 0.3F;
                        idx++;
                    }
                }
            }
        }
    }

    private ExplosionFastMath() {
    }

    /** Callback tested per voxel along a DDA segment; returns true when the ray is occluded. */
    @FunctionalInterface
    public interface VoxelOccluder {
        boolean isOccluded(int bx, int by, int bz);
    }

    /** Walks a segment identically to {@code BlockGetter#traverseBlocks} without allocating Vec3/ClipContext. */
    public static boolean isRayOccluded(
            double fromX, double fromY, double fromZ,
            double toX, double toY, double toZ,
            VoxelOccluder occluder) {
        if (fromX == toX && fromY == toY && fromZ == toZ) {
            return false;
        }
        double endX = toX + (-1.0E-7D) * (fromX - toX);
        double endY = toY + (-1.0E-7D) * (fromY - toY);
        double endZ = toZ + (-1.0E-7D) * (fromZ - toZ);
        double startX = fromX + (-1.0E-7D) * (toX - fromX);
        double startY = fromY + (-1.0E-7D) * (toY - fromY);
        double startZ = fromZ + (-1.0E-7D) * (toZ - fromZ);
        int bx = floor(startX);
        int by = floor(startY);
        int bz = floor(startZ);
        if (occluder.isOccluded(bx, by, bz)) {
            return true;
        }
        double dx = endX - startX;
        double dy = endY - startY;
        double dz = endZ - startZ;
        int stepX = sign(dx);
        int stepY = sign(dy);
        int stepZ = sign(dz);
        double tDeltaX = stepX == 0 ? Double.MAX_VALUE : (double) stepX / dx;
        double tDeltaY = stepY == 0 ? Double.MAX_VALUE : (double) stepY / dy;
        double tDeltaZ = stepZ == 0 ? Double.MAX_VALUE : (double) stepZ / dz;
        double tMaxX = tDeltaX * (stepX > 0 ? 1.0D - frac(startX) : frac(startX));
        double tMaxY = tDeltaY * (stepY > 0 ? 1.0D - frac(startY) : frac(startY));
        double tMaxZ = tDeltaZ * (stepZ > 0 ? 1.0D - frac(startZ) : frac(startZ));
        while (tMaxX <= 1.0D || tMaxY <= 1.0D || tMaxZ <= 1.0D) {
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    bx += stepX;
                    tMaxX += tDeltaX;
                } else {
                    bz += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else if (tMaxY < tMaxZ) {
                by += stepY;
                tMaxY += tDeltaY;
            } else {
                bz += stepZ;
                tMaxZ += tDeltaZ;
            }
            if (occluder.isOccluded(bx, by, bz)) {
                return true;
            }
        }
        return false;
    }

    /** Hashes 3D block coordinates into a power-of-two direct-mapped cache slot. */
    public static int cacheSlot(int bx, int by, int bz, int mask) {
        int h = bx * 73856093 ^ by * 19349663 ^ bz * 83492791;
        return (h ^ (h >>> 16)) & mask;
    }

    private static int floor(double value) {
        int i = (int) value;
        return value < (double) i ? i - 1 : i;
    }

    private static int sign(double value) {
        if (value == 0.0D) {
            return 0;
        }
        return value > 0.0D ? 1 : -1;
    }

    private static double frac(double value) {
        return value - (double) floorLong(value);
    }

    private static long floorLong(double value) {
        long l = (long) value;
        return value < (double) l ? l - 1L : l;
    }
}
