/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.math;

/**
 * A rotation stored in degrees.
 */
public interface Rotations {

    Rotations ZERO = ofDegrees(0.0D, 0.0D, 0.0D);

    static Rotations ofDegrees(double x, double y, double z) {
        return new RotationsImpl(x, y, z);
    }

    double x();

    double y();

    double z();

    Rotations withX(double x);

    Rotations withY(double y);

    Rotations withZ(double z);

    Rotations add(double x, double y, double z);

    default Rotations subtract(double x, double y, double z) {
        return add(-x, -y, -z);
    }
}
