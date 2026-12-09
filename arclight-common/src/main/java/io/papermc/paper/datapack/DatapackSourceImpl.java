/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.datapack;

record DatapackSourceImpl(String name) implements DatapackSource {

    @Override
    public String toString() {
        return this.name;
    }
}
