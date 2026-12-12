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

//? >= 1.21.11 {
/*import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
*///?} else {
import net.minecraft.client.renderer.RenderType;
//?}

public final class DollRenderUtil {
    private DollRenderUtil() {
    }

    //? >= 26.3 {
    /*public static RenderType entityTranslucentCull(DollResourceId texture) {
        return RenderTypes.entityTranslucentCull(DollMinecraftResourceUtil.nativeId(texture));
    }
    *///?} else if >= 26.1.2 {
    /*public static RenderType entityTranslucentCull(DollResourceId texture) {
        return RenderTypes.entityTranslucentCullItemTarget(DollMinecraftResourceUtil.nativeId(texture));
    }
    *///?} else if >= 1.21.11 {
    /*public static RenderType entityTranslucentCull(DollResourceId texture) {
        return RenderTypes.itemEntityTranslucentCull(DollMinecraftResourceUtil.nativeId(texture));
    }
    *///?} else {
    public static RenderType entityTranslucentCull(DollResourceId texture) {
        return RenderType.itemEntityTranslucentCull(DollMinecraftResourceUtil.nativeId(texture));
    }
    //?}

    //? >= 1.21.11 {
    /*public static RenderType entityTranslucent(DollResourceId texture) {
        return RenderTypes.entityTranslucent(DollMinecraftResourceUtil.nativeId(texture));
    }
    *///?} else {
    public static RenderType entityTranslucent(DollResourceId texture) {
        return RenderType.entityTranslucent(DollMinecraftResourceUtil.nativeId(texture));
    }
    //?}

    // Use the regular entity pipeline for every preview version. Emissive
    // RenderTypes bypass directional entity lighting, making all faces equally
    // bright and defeating the preview's intended depth cues.
    //? >= 1.21.11 {
    /*public static RenderType previewTranslucent(DollResourceId texture) {
        return RenderTypes.entityTranslucent(DollMinecraftResourceUtil.nativeId(texture));
    }
    *///?} else {
    public static RenderType previewTranslucent(DollResourceId texture) {
        return RenderType.entityTranslucent(DollMinecraftResourceUtil.nativeId(texture));
    }
    //?}

}
