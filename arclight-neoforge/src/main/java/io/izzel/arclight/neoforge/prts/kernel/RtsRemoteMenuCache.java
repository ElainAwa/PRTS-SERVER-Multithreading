/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.prts.kernel;

import java.util.concurrent.ConcurrentHashMap;

/** Caches reflective class-hierarchy checks for RtsRemoteMenuCompat.isInstanceOf(Object, String)
 * per target class name and runtime class to eliminate per-tick Class.forName exceptions. */
public final class RtsRemoteMenuCache {

    private static final ConcurrentHashMap<String, ClassValue<Boolean>> CACHE = new ConcurrentHashMap<>();

    private RtsRemoteMenuCache() {
    }

    public static boolean isInstanceOf(Object obj, String className) {
        if (obj == null || className == null || className.isEmpty()) {
            return false;
        }
        ClassValue<Boolean> cv = CACHE.computeIfAbsent(className, name -> new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                try {
                    Class<?> target = Class.forName(name, false, type.getClassLoader());
                    return target.isAssignableFrom(type);
                } catch (ClassNotFoundException | LinkageError ignored) {
                    return Boolean.FALSE;
                }
            }
        });
        return cv.get(obj.getClass());
    }
}
