/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.math;

record RotationsImpl(double x, double y, double z) implements Rotations {

    @Override
    public RotationsImpl withX(double x) {
        return new RotationsImpl(x, this.y, this.z);
    }

    @Override
    public RotationsImpl withY(double y) {
        return new RotationsImpl(this.x, y, this.z);
    }

    @Override
    public RotationsImpl withZ(double z) {
        return new RotationsImpl(this.x, this.y, z);
    }

    @Override
    public RotationsImpl add(double x, double y, double z) {
        return new RotationsImpl(this.x + x, this.y + y, this.z + z);
    }
}
