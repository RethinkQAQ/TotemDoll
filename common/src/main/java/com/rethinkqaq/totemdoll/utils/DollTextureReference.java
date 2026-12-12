/*
 * Totem Doll
 * Copyright (C) 2026 Rethink_QAQ
 *
 * This file is part of Totem Doll.
 *
 * Totem Doll is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option) any
 * later version.
 *
 * Totem Doll is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR
 * A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Lesser General Public License along
 * with Totem Doll. If not, see <https://www.gnu.org/licenses/>.
 */

package com.rethinkqaq.totemdoll.utils;

/** Resolves a style texture without treating Minecraft resource IDs as filesystem paths. */
public final class DollTextureReference {
    public static String normalize(String value) {
        if (value == null || value.isBlank() || value.contains("..")) {
            throw new IllegalArgumentException("Invalid texture reference: " + value);
        }
        value = value.replace('\\', '/');
        if (isVanilla(value)) {
            DollResourceId id = DollResourceId.parse(value);
            if (!id.path().startsWith("textures/") || !isPngPath(id.path())) {
                throw new IllegalArgumentException("Invalid Minecraft texture: " + value);
            }
            return id.toString();
        }
        if (!isPngPath(value)) {
            throw new IllegalArgumentException("Invalid relative texture: " + value);
        }
        return value;
    }

    private static boolean isPngPath(String path) {
        return path.matches("[a-z0-9_./-]+\\.png") && !path.startsWith("/") && !path.contains("//")
                && !path.startsWith("./") && !path.contains("/./");
    }

    public static boolean isVanilla(String value) {
        return value.startsWith("minecraft:");
    }

    public static DollResourceId resolve(DollResourceId source, String value) {
        String reference = normalize(value);
        return isVanilla(reference) ? DollResourceId.parse(reference) : source.resolve(reference);
    }

    private DollTextureReference() {}
}
