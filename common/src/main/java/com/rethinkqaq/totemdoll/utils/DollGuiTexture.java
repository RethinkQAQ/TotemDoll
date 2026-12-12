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

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
//? >= 26.4 {
/*import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
*///?} else {
import net.minecraft.client.renderer.texture.DynamicTexture;
//?}
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

/** A temporary GUI texture backed by the texture API of the active Minecraft version. */
public final class DollGuiTexture implements AutoCloseable {
    private static final AtomicLong NEXT_ID = new AtomicLong();

    private final DollResourceId id;
    //? >= 26.4 {
    /*private final TextureResources resources;
    *///?} else {
    private final DynamicTexture texture;
    //?}

    private DollGuiTexture(DollResourceId id, NativeImage image) {
        this.id = id;
        //? >= 26.4 {
        /*resources = TextureResources.from2dImage(() -> id.toString(), image);
        image.close();
        Minecraft.getInstance().getTextureManager().registerProvider(
                DollMinecraftResourceUtil.nativeId(id), new ExternalTextureProvider(resources));
        *///?} else {
        texture = new DynamicTexture(
                //? >= 1.21.5 {
                /*() -> id.toString(),
                *///?}
                image
        );
        Minecraft.getInstance().getTextureManager().register(DollMinecraftResourceUtil.nativeId(id), texture);
        //?}
    }

    public static DollGuiTexture load(Path path) throws IOException {
        DollResourceId id = DollResourceId.of(
                "totemdoll", "dynamic/gui_preview_" + NEXT_ID.incrementAndGet());
        try (var input = Files.newInputStream(path)) {
            NativeImage image = NativeImage.read(input);
            return new DollGuiTexture(id, image);
        }
    }

    public DollResourceId id() {
        return id;
    }

    @Override
    public void close() {
        Minecraft.getInstance().getTextureManager().release(DollMinecraftResourceUtil.nativeId(id));
        // ExternalTextureProvider deliberately does not own the externally supplied handle.
        // Close it after removing the manager entry to avoid leaking its GPU resources.
        //? >= 26.4 {
        /*resources.close();
        *///?}
    }
}
