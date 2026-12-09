/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.stage;

/** Bit-identical pure-math kernels for vanilla world-generation hotspots. */
public final class WorldgenFastMath {

    /** Reusable mutable {@link net.minecraft.world.level.levelgen.DensityFunction.FunctionContext}
     * for single-threaded chunk generation loops to avoid per-sample context allocations. */
    public static final class MutablePointContext
            implements net.minecraft.world.level.levelgen.DensityFunction.FunctionContext {
        public int x;
        public int y;
        public int z;

        @Override
        public int blockX() {
            return this.x;
        }

        @Override
        public int blockY() {
            return this.y;
        }

        @Override
        public int blockZ() {
            return this.z;
        }
    }

    private static final double SHIFT_UP_EPSILON = 1.0E-7F;

    private WorldgenFastMath() {
    }

    /** Evaluates 3D improved Perlin noise bit-for-bit identically to {@code ImprovedNoise#noise}. */
    public static double improvedNoise(
            byte[] p,
            double xo,
            double yo,
            double zo,
            double x,
            double y,
            double z,
            double yScale,
            double yMax) {
        double sx = x + xo;
        double sy = y + yo;
        double sz = z + zo;
        int gx = floor(sx);
        int gy = floor(sy);
        int gz = floor(sz);
        double dx = sx - gx;
        double dy = sy - gy;
        double dz = sz - gz;
        double shift;
        if (yScale != 0.0) {
            double clamped = yMax >= 0.0 && yMax < dy ? yMax : dy;
            shift = (double) floor(clamped / yScale + SHIFT_UP_EPSILON) * yScale;
        } else {
            shift = 0.0;
        }
        return improvedNoiseSampleAndLerp(p, gx, gy, gz, dx, dy - shift, dz, dy);
    }

    /** Evaluates 8-corner Perlin dot products and smoothstep interpolation bit-for-bit. */
    public static double improvedNoiseSampleAndLerp(
            byte[] p,
            int gridX,
            int gridY,
            int gridZ,
            double deltaX,
            double weirdDeltaY,
            double deltaZ,
            double deltaY) {
        int i = p[gridX & 255] & 255;
        int j = p[(gridX + 1) & 255] & 255;
        int k = p[(i + gridY) & 255] & 255;
        int l = p[(i + gridY + 1) & 255] & 255;
        int m = p[(j + gridY) & 255] & 255;
        int n = p[(j + gridY + 1) & 255] & 255;

        double dx1 = deltaX - 1.0;
        double dy1 = weirdDeltaY - 1.0;
        double dz1 = deltaZ - 1.0;

        double c000 = gradDot(p[(k + gridZ) & 255] & 15, deltaX, weirdDeltaY, deltaZ);
        double c100 = gradDot(p[(m + gridZ) & 255] & 15, dx1, weirdDeltaY, deltaZ);
        double c010 = gradDot(p[(l + gridZ) & 255] & 15, deltaX, dy1, deltaZ);
        double c110 = gradDot(p[(n + gridZ) & 255] & 15, dx1, dy1, deltaZ);
        double c001 = gradDot(p[(k + gridZ + 1) & 255] & 15, deltaX, weirdDeltaY, dz1);
        double c101 = gradDot(p[(m + gridZ + 1) & 255] & 15, dx1, weirdDeltaY, dz1);
        double c011 = gradDot(p[(l + gridZ + 1) & 255] & 15, deltaX, dy1, dz1);
        double c111 = gradDot(p[(n + gridZ + 1) & 255] & 15, dx1, dy1, dz1);

        double fx = deltaX * deltaX * deltaX * (deltaX * (deltaX * 6.0 - 15.0) + 10.0);
        double fy = deltaY * deltaY * deltaY * (deltaY * (deltaY * 6.0 - 15.0) + 10.0);
        double fz = deltaZ * deltaZ * deltaZ * (deltaZ * (deltaZ * 6.0 - 15.0) + 10.0);

        double x00 = c000 + fx * (c100 - c000);
        double x10 = c010 + fx * (c110 - c010);
        double y0 = x00 + fy * (x10 - x00);
        double x01 = c001 + fx * (c101 - c001);
        double x11 = c011 + fx * (c111 - c011);
        double y1 = x01 + fy * (x11 - x01);
        return y0 + fz * (y1 - y0);
    }

    /** Computes the 16-entry Perlin gradient dot product without array indirection. */
    public static double gradDot(int hash15, double x, double y, double z) {
        return switch (hash15) {
            case 0, 12 -> x + y;
            case 1, 14 -> -x + y;
            case 2 -> x - y;
            case 3 -> (-x - y) + 0.0;
            case 4 -> x + z;
            case 5 -> -x + z;
            case 6 -> x - z;
            case 7 -> (-x - z) + 0.0;
            case 8 -> y + z;
            case 9, 13 -> -y + z;
            case 10 -> y - z;
            case 11, 15 -> (-y - z) + 0.0;
            default -> 0.0;
        };
    }

    /** Computes exact squared 7D Euclidean distance to flattened {@code [min, max]} bounds. */
    public static long climateDistance7(long[] bounds, long[] values) {
        long sum = 0L;
        long d;

        d = axisDistance(bounds[0], bounds[1], values[0]);
        sum += d * d;
        d = axisDistance(bounds[2], bounds[3], values[1]);
        sum += d * d;
        d = axisDistance(bounds[4], bounds[5], values[2]);
        sum += d * d;
        d = axisDistance(bounds[6], bounds[7], values[3]);
        sum += d * d;
        d = axisDistance(bounds[8], bounds[9], values[4]);
        sum += d * d;
        d = axisDistance(bounds[10], bounds[11], values[5]);
        sum += d * d;
        d = axisDistance(bounds[12], bounds[13], values[6]);
        sum += d * d;
        return sum;
    }

    /** Wraps a coordinate into the Perlin precision window bit-for-bit identically to {@code PerlinNoise#wrap}. */
    public static double perlinWrap(double value) {
        double scaled = value / 3.3554432E7 + 0.5;
        long floor = (long) scaled;
        if (scaled < (double) floor) {
            floor--;
        }
        return value - (double) floor * 3.3554432E7;
    }

    /** Finds the last spline control-point index with {@code locations[i] <= value} without lambda capture. */
    public static int splineIntervalStart(float[] locations, float value) {
        int min = 0;
        int len = locations.length;
        while (len > 0) {
            int half = len >>> 1;
            int mid = min + half;
            if (value < locations[mid]) {
                len = half;
            } else {
                min = mid + 1;
                len -= half + 1;
            }
        }
        return min - 1;
    }

    private static long axisDistance(long min, long max, long value) {
        long above = value - max;
        if (above > 0L) {
            return above;
        }
        long below = min - value;
        return below > 0L ? below : 0L;
    }

    private static int floor(double value) {
        int i = (int) value;
        return value < (double) i ? i - 1 : i;
    }
}
