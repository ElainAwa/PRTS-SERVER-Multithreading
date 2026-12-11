/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.ban;

record BanListTypeImpl<T>(Class<T> typeClass) implements BanListType<T> {
}
