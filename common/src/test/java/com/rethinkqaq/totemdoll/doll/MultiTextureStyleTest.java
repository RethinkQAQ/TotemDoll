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

package com.rethinkqaq.totemdoll.doll;

import com.google.gson.JsonParser;
import com.rethinkqaq.totemdoll.doll.bone.DollBoneModels;
import com.rethinkqaq.totemdoll.doll.bone.DollBoneModelLoader;
import com.rethinkqaq.totemdoll.utils.DollResourceId;
import com.rethinkqaq.totemdoll.utils.DollTextureReference;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

public class MultiTextureStyleTest {
    private static final String TOTEM = "minecraft:textures/item/totem_of_undying.png";
    private static final String STYLE = """
            {"format":3,"id":"fixture:mixed","name":"Mixed",
              "model":{"type":"mesh","geometry":"models/geometry.json"},
              "textures":{"base":"textures/base.png","prop":"%s","detail":"textures/detail.png"},
              "skin":{"supported":true,"format":"minecraft_64x64","target":"base"}}
            """.formatted(TOTEM);
    private static final String GEOMETRY = """
            {"format":1,"bones":[{"name":"root","cubes":[{"origin":[0,0,0],"size":[4,4,0],
              "faces":{"north":{"uv":[0,0,16,16]},"south":{"uv":[0,0,16,16],"texture":"prop"}}}]}]}
            """;

    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void validatesTexturePaths() {
        var source = DollResourceId.parse("fixture:styles/mixed/style.json");
        assertEquals("fixture:styles/mixed/textures/base.png",
                DollTextureReference.resolve(source, "textures/base.png").toString());
        assertEquals(TOTEM, DollTextureReference.resolve(source, TOTEM).toString());
        for (String illegal : new String[]{"../a.png", "/a.png", "C:/a.png", "other:textures/a.png",
                "minecraft:models/a.png", "textures/./a.png", "minecraft:textures//a.png"}) {
            assertThrows(IllegalArgumentException.class, () -> DollTextureReference.resolve(source, illegal));
        }
    }

    @Test public void retainsSlotsAcrossCreationRebuildExportAndImport() throws Exception {
        byte[] originalSkin;
        byte[] replacementSkin;
        try (var original = getClass().getResourceAsStream("/assets/totemdoll/styles/alex/textures/base.png");
             var replacement = getClass().getResourceAsStream("/assets/totemdoll/styles/steve/textures/base.png")) {
            assertNotNull(original);
            assertNotNull(replacement);
            originalSkin = original.readAllBytes();
            replacementSkin = replacement.readAllBytes();
        }
        Path config = temporary.newFolder("config").toPath();
        Path generated = DollLocalStyleStore.initialize(config, temporary.newFolder("game").toPath());
        Path skin = temporary.newFile("custom.png").toPath();
        Files.write(skin, replacementSkin);
        String root = "fixture:styles/mixed/";
        Map<String, byte[]> resources = new LinkedHashMap<>();
        resources.put(root + "style.json", utf8(STYLE));
        resources.put(root + "models/geometry.json", utf8(GEOMETRY));
        resources.put(root + "textures/base.png", originalSkin);
        resources.put(root + "textures/detail.png", originalSkin);
        resources.put(TOTEM, new byte[]{1});
        ResourceManager initial = manager(resources);
        DollStyle template = DollStyleLoader.reload(initial).getFirst();
        assertTrue(template.invalidReason(), template.isTemplate());
        var cube = DollBoneModels.get(template.id()).roots().getFirst().cubes().getFirst();
        assertEquals("base", cube.faces().get("north").textureSlot());
        assertEquals("prop", cube.faces().get("south").textureSlot());

        var localId = DollLocalStyleStore.importSkin(template, skin, "Custom", initial);
        DollLocalStyleStore.rebuildGeneratedPack();
        loadGenerated(generated, resources);
        DollStyle local = DollStyles.find(localId);
        assertNotNull(local);
        assertTrue(local.invalidReason(), local.isAvailable());
        assertEquals(TOTEM, local.textures().get("prop").toString());
        assertArrayEquals(replacementSkin, resources.get(local.textures().get("base").toString()));
        assertArrayEquals(originalSkin, resources.get(local.textures().get("detail").toString()));

        Path zip = temporary.newFile("exported.zip").toPath();
        DollLocalStyleStore.exportStyle(local, zip);
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            String directory = "styles/" + localId.path() + "/";
            assertNotNull(archive.getEntry(directory + "textures/skin.png"));
            assertNotNull(archive.getEntry(directory + "textures/template/textures/detail.png"));
            assertEquals(5, archive.size());
            try (var entry = archive.getInputStream(archive.getEntry(directory + "style.json"))) {
                var manifest = JsonParser.parseString(new String(entry.readAllBytes(), StandardCharsets.UTF_8));
                assertEquals(TOTEM, manifest.getAsJsonObject().getAsJsonObject("textures").get("prop").getAsString());
            }
        }
        assertTrue(DollLocalStyleStore.delete(local));
        loadGenerated(generated, resources);
        DollLocalStyleStore.importZip(zip);
        loadGenerated(generated, resources);
        DollStyle imported = DollStyles.find(localId);
        assertEquals(DollStyleOrigin.IMPORTED, imported.origin());
        assertTrue(imported.invalidReason(), imported.isAvailable());
        assertArrayEquals(replacementSkin, resources.get(imported.textures().get("base").toString()));
        assertEquals(TOTEM, imported.textures().get("prop").toString());

        resources.remove(TOTEM);
        assertTrue(DollStyleLoader.reload(manager(resources)).stream()
                .allMatch(style -> !style.isAvailable() && style.invalidReason().contains("Missing texture prop")));
        resources.put(TOTEM, new byte[]{1});
        resources.put(root + "models/geometry.json", utf8(GEOMETRY.replace("\"prop\"", "\"unknown\"")));
        assertTrue(DollStyleLoader.reload(manager(resources)).stream()
                .anyMatch(style -> style.id().equals(template.id()) && style.invalidReason().contains("Unknown texture slot")));
    }

    @Test public void bothBuiltInTemplatesUseTheVanillaTotemAndAReplaceableSkin() throws Exception {
        Map<String, byte[]> resources = new LinkedHashMap<>();
        resources.put(TOTEM, new byte[]{1});
        for (String name : new String[]{"alex_with_totem", "steve_with_totem"}) {
            for (String file : new String[]{"style.json", "models/geometry.json", "textures/base.png"}) {
                String path = "styles/" + name + "/" + file;
                try (var input = getClass().getResourceAsStream("/assets/totemdoll/" + path)) {
                    assertNotNull(path, input);
                    resources.put("totemdoll:" + path, input.readAllBytes());
                }
            }
        }
        ResourceManager manager = manager(resources);
        for (String name : new String[]{"alex_with_totem", "steve_with_totem"}) {
            var source = DollResourceId.parse("totemdoll:styles/" + name + "/style.json");
            var json = JsonParser.parseString(new String(resources.get(source.toString()), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            var skin = json.getAsJsonObject("skin");
            assertTrue(skin.get("supported").getAsBoolean());
            assertEquals("base", skin.get("target").getAsString());
            Map<String, DollResourceId> textures = new LinkedHashMap<>();
            json.getAsJsonObject("textures").entrySet().forEach(entry -> textures.put(entry.getKey(),
                    DollTextureReference.resolve(source, entry.getValue().getAsString())));
            assertEquals(TOTEM, textures.get("totem").toString());
            var model = DollBoneModelLoader.load(manager, source, json, json.getAsJsonObject("model"),
                    textures, new LinkedHashMap<>(Map.of("firstperson", false, "punchy", false)));
            var prop = model.roots().getFirst().cubes().getFirst();
            assertEquals(0F, prop.depth(), 0F);
            assertEquals(2, prop.faces().size());
            assertTrue(prop.faces().values().stream().allMatch(face -> face.textureSlot().equals("totem")));
        }
    }

    private static byte[] utf8(String source) {
        return source.getBytes(StandardCharsets.UTF_8);
    }

    private static void loadGenerated(Path generated, Map<String, byte[]> resources) throws Exception {
        resources.keySet().removeIf(id -> id.contains(":styles/generated/") || id.contains(":styles/imported/"));
        Path assets = generated.resolve("assets");
        if (!Files.isDirectory(assets)) {
            DollStyleLoader.reload(manager(resources));
            return;
        }
        try (var paths = Files.walk(assets)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                Path relative = assets.relativize(file);
                resources.put(relative.getName(0) + ":" + relative.subpath(1, relative.getNameCount()).toString().replace('\\', '/'),
                        Files.readAllBytes(file));
            }
        }
        DollStyleLoader.reload(manager(resources));
    }

    // The ResourceManager predicate and native identifier types differ across versions.
    private static ResourceManager manager(Map<String, byte[]> resources) {
        return (ResourceManager) Proxy.newProxyInstance(ResourceManager.class.getClassLoader(),
                new Class<?>[]{ResourceManager.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getResource" -> Optional.ofNullable(resources.get(args[0].toString()))
                            .map(MultiTextureStyleTest::resource);
                    case "listResources" -> {
                        var result = new LinkedHashMap<>();
                        resources.forEach((id, data) -> {
                            if (id.endsWith("/style.json")) result.put(
                                    com.rethinkqaq.totemdoll.utils.DollMinecraftResourceUtil.nativeId(DollResourceId.parse(id)),
                                    resource(data));
                        });
                        yield result;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Resource resource(byte[] data) {
        return new Resource(null, () -> new ByteArrayInputStream(data));
    }
}
