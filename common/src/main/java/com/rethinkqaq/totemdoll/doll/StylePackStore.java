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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.rethinkqaq.totemdoll.Constants;
import com.rethinkqaq.totemdoll.utils.DollResourceId;
import com.rethinkqaq.totemdoll.utils.DollTextureReference;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Portable style-pack import/export storage for the version-independent format-3 runtime. */
public final class StylePackStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_BYTES = 64L * 1024L * 1024L;
    private static final int MAX_DOCUMENT_CHARS = 2048;
    private static final int MAX_DOCUMENT_LINES = 8;
    private static Path stylesDirectory;
    private static Path generatedPackDirectory;

    public static void initialize(Path styles, Path generated) throws IOException {
        stylesDirectory = styles;
        generatedPackDirectory = generated;
        Files.createDirectories(stylesDirectory.resolve("imported"));
    }

    public static void importZip(Path zip) throws IOException {
        String key = uniqueKey(zip.getFileName().toString().replaceFirst("\\.[^.]+$", ""));
        Path target = stylesDirectory.resolve("imported").resolve(key);
        Files.createDirectories(target);
        long total = 0;
        try (InputStream input = Files.newInputStream(zip); ZipInputStream archive = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = archive.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                Path file = safeResolve(target, entry.getName());
                Files.createDirectories(file.getParent());
                total += Files.copy(archive, file, StandardCopyOption.REPLACE_EXISTING);
                if (total > MAX_BYTES) throw new IOException("Style pack exceeds 64 MiB");
            }
        } catch (Exception exception) {
            deleteTree(target);
            throw exception;
        }
        try {
            validateImportedPack(target);
        } catch (Exception exception) {
            deleteTree(target);
            throw exception;
        }
    }

    public static void importFolder(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) throw new IOException("Selected folder does not exist");
        String key = uniqueKey(folder.getFileName().toString());
        Path target = stylesDirectory.resolve("imported").resolve(key);
        copyTree(folder, target);
        try {
            validateImportedPack(target);
        } catch (Exception exception) {
            deleteTree(target);
            throw exception;
        }
    }

    public static void compileImported() throws IOException {
        Path imported = stylesDirectory.resolve("imported");
        if (!Files.isDirectory(imported)) return;
        try (var packs = Files.list(imported)) {
            for (Path pack : packs.filter(Files::isDirectory).toList()) {
                DollStylePackMetadata metadata = readPackMetadata(pack, pack.getFileName().toString());
                try (var styles = Files.walk(pack)) {
                    for (Path style : styles.filter(path -> path.getFileName().toString().equals("style.json")).toList()) {
                        try {
                            compileStyle(pack.getFileName().toString(), style, metadata);
                        } catch (Exception exception) {
                            Constants.LOG.warn("Style in imported pack is unavailable: {}", style, exception);
                            writeUnavailableStyle(pack.getFileName().toString(), style, metadata, exception);
                        }
                    }
                } catch (Exception exception) {
                    Constants.LOG.warn("Skipping imported style pack {}", pack, exception);
                }
            }
        }
    }

    private static void compileStyle(String packKey, Path styleFile, DollStylePackMetadata metadata) throws IOException {
        JsonObject style = read(styleFile);
        if (!style.has("format") || style.get("format").getAsInt() != 3) throw new IOException("Expected format 3");
        DollResourceId id = DollResourceId.tryParse(style.get("id").getAsString());
        if (id == null) throw new IOException("Invalid style id");
        String key = safeName(packKey) + "/" + safeName(id.path());
        Path root = styleFile.getParent();
        JsonObject model = style.getAsJsonObject("model");
        if (model == null) throw new IOException("Missing model");
        String type = model.get("type").getAsString();
        if (!"mesh".equals(type)) throw new IOException("Unsupported model type " + type);
        Path styleTarget = generatedPackDirectory.resolve("assets").resolve(id.namespace())
                .resolve("styles/imported").resolve(key).resolve("style.json");
        copyModelFile(root, model, "geometry", styleTarget.getParent().resolve("models/geometry.json"));
        if (model.has("animations")) copyModelFile(root, model, "animations", styleTarget.getParent().resolve("models/animations.json"));
        model.addProperty("geometry", "models/geometry.json");
        if (model.has("animations")) model.addProperty("animations", "models/animations.json");
        JsonObject textures = style.getAsJsonObject("textures");
        if (textures == null || !textures.has("base")) throw new IOException("Missing textures.base");
        for (String slot : textures.keySet()) {
            String value = DollTextureReference.normalize(safePath(textures, slot));
            if (DollTextureReference.isVanilla(value)) continue;
            Path target = styleTarget.getParent().resolve(value).normalize();
            if (!target.startsWith(styleTarget.getParent().normalize())) throw new IOException("Invalid texture path");
            Files.createDirectories(target.getParent());
            Files.copy(safeResolve(root, value), target, StandardCopyOption.REPLACE_EXISTING);
        }
        style.addProperty("origin", "imported");
        writePackMetadata(styleTarget.getParent().resolve("pack_metadata.json"), metadata);
        write(styleTarget, style);
    }

    private static void writeUnavailableStyle(String packKey, Path styleFile,
                                              DollStylePackMetadata metadata, Exception exception) {
        try {
            JsonObject source = read(styleFile);
            DollResourceId sourceId = source != null && source.has("id")
                    ? DollResourceId.tryParse(source.get("id").getAsString()) : null;
            String relative = styleFile.getParent().relativize(styleFile).toString();
            DollResourceId id = sourceId != null ? sourceId
                    : DollResourceId.of(Constants.MOD_ID,
                    "invalid_" + safeName(packKey) + "_" + safeName(relative));
            String name = source != null && source.has("name")
                    ? source.get("name").getAsString() : id.toString();
            Path target = generatedPackDirectory.resolve("assets").resolve(id.namespace())
                    .resolve("styles/imported").resolve(safeName(packKey)).resolve(safeName(id.path()))
                    .resolve("style.json");
            JsonObject unavailable = new JsonObject();
            unavailable.addProperty("format", 3);
            unavailable.addProperty("id", id.toString());
            unavailable.addProperty("name", name);
            unavailable.addProperty("origin", "imported");
            unavailable.addProperty("invalid", true);
            unavailable.addProperty("invalid_reason", exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
            writePackMetadata(target.getParent().resolve("pack_metadata.json"), metadata);
            write(target, unavailable);
        } catch (Exception placeholderException) {
            Constants.LOG.error("Could not create unavailable style entry for {}", styleFile, placeholderException);
        }
    }

    public static boolean deleteImported(DollStyle style) {
        if (stylesDirectory == null || style.origin() != DollStyleOrigin.IMPORTED) return false;
        String storageKey = style.packMetadata() == null ? null : style.packMetadata().storageKey();
        if (storageKey == null || storageKey.isBlank()) storageKey = storageKeyFromSource(style.definitionSource());
        if (storageKey == null || storageKey.isBlank()) return false;
        Path imported = stylesDirectory.resolve("imported").normalize();
        Path target = imported.resolve(storageKey).normalize();
        if (!target.startsWith(imported) || !Files.isDirectory(target)) return false;
        try {
            deleteTree(target);
            return true;
        } catch (IOException exception) {
            Constants.LOG.error("Could not delete imported style pack {}", storageKey, exception);
            return false;
        }
    }

    private static String storageKeyFromSource(DollResourceId source) {
        if (source == null) return null;
        String[] parts = source.path().split("/");
        for (int index = 0; index + 1 < parts.length; index++) {
            if ("imported".equals(parts[index])) return parts[index + 1];
        }
        return null;
    }

    private static DollStylePackMetadata readPackMetadata(Path pack, String storageKey) throws IOException {
        JsonObject object = new JsonObject();
        if (Files.isRegularFile(pack.resolve("pack.json"))) {
            try {
                object = read(pack.resolve("pack.json"));
            } catch (Exception exception) {
                Constants.LOG.warn("Could not read metadata from imported style pack {}", pack, exception);
            }
        }
        Path license = findDocument(pack, "license", "copying", "notice");
        Path readme = findDocument(pack, "readme");
        String licenseName = license == null ? stringOrDefault(object, "license_name", null)
                : license.getFileName().toString();
        String licenseSummary = license == null ? stringOrDefault(object, "license_summary", null)
                : safeSummary(license);
        String readmeName = readme == null ? stringOrDefault(object, "readme_name", null)
                : readme.getFileName().toString();
        String readmeSummary = readme == null ? stringOrDefault(object, "readme_summary", null)
                : safeSummary(readme);
        return new DollStylePackMetadata(
                stringOrDefault(object, "id", null),
                stringOrDefault(object, "name", storageKey),
                stringOrDefault(object, "author", "Unknown"),
                licenseName, licenseSummary, readmeName, readmeSummary,
                storageKey);
    }

    private static String safeSummary(Path path) {
        try {
            return readSummary(path);
        } catch (IOException exception) {
            Constants.LOG.warn("Could not read imported style document {}", path, exception);
            return null;
        }
    }

    private static void writePackMetadata(Path target, DollStylePackMetadata metadata) throws IOException {
        JsonObject object = new JsonObject();
        addNullable(object, "id", metadata.id());
        addNullable(object, "name", metadata.name());
        addNullable(object, "author", metadata.author());
        addNullable(object, "license_name", metadata.licenseName());
        addNullable(object, "license_summary", metadata.licenseSummary());
        addNullable(object, "readme_name", metadata.readmeName());
        addNullable(object, "readme_summary", metadata.readmeSummary());
        addNullable(object, "storage_key", metadata.storageKey());
        write(target, object);
    }

    private static void addNullable(JsonObject object, String key, String value) {
        if (value != null) object.addProperty(key, value);
    }

    private static String stringOrDefault(JsonObject object, String key, String fallback) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : fallback;
    }

    private static Path findDocument(Path root, String... prefixes) throws IOException {
        try (var files = Files.list(root)) {
            return files.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        for (String prefix : prefixes) {
                            if (name.equals(prefix) || name.startsWith(prefix + ".")) return true;
                        }
                        return false;
                    })
                    .findFirst().orElse(null);
        }
    }

    private static String readSummary(Path path) throws IOException {
        StringBuilder text = new StringBuilder();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            char[] buffer = new char[512];
            int count;
            while (text.length() < MAX_DOCUMENT_CHARS
                    && (count = reader.read(buffer, 0, Math.min(buffer.length, MAX_DOCUMENT_CHARS - text.length()))) != -1) {
                text.append(buffer, 0, count);
            }
        }
        String[] lines = text.toString().replace("\r\n", "\n").split("\n");
        StringBuilder summary = new StringBuilder();
        for (int index = 0; index < Math.min(lines.length, MAX_DOCUMENT_LINES); index++) {
            if (index > 0) summary.append('\n');
            summary.append(lines[index].trim());
        }
        if (lines.length > MAX_DOCUMENT_LINES || text.length() >= MAX_DOCUMENT_CHARS) summary.append("\n...");
        return summary.toString().trim();
    }


    public static void exportLocal(DollStyle style, Path zip) throws IOException {
        if (!style.isLocal() || style.origin() == DollStyleOrigin.BUILTIN) {
            throw new IOException("Only local styles can be exported");
        }
        Path source = sourceDirectory(style);
        try (OutputStream output = Files.newOutputStream(zip); ZipOutputStream archive = new ZipOutputStream(output)) {
            JsonObject exportedStyle = read(source.resolve("style.json"));
            JsonObject model = exportedStyle.getAsJsonObject("model");
            String modelType = model.get("type").getAsString();
            if (!"mesh".equals(modelType)) throw new IOException("Unsupported model type " + modelType);
            Path geometryFile = resolveModelFile(source, model, "geometry");
            Path animationFile = model.has("animations") ? resolveModelFile(source, model, "animations") : null;
            model.addProperty("geometry", "models/geometry.json");
            if (animationFile != null) model.addProperty("animations", "models/animations.json");
            JsonObject textures = exportedStyle.getAsJsonObject("textures");
            if (textures == null) { textures = new JsonObject(); exportedStyle.add("textures", textures); }
            JsonObject exportedTextures = new JsonObject();
            var packedTextures = new java.util.HashSet<String>();
            boolean local = style.origin() == DollStyleOrigin.LOCAL;
            String skinSlot = style.skin() == null ? "base" : style.skin().textureSlot();
            for (var entry : textures.entrySet()) {
                String relative = DollTextureReference.normalize(entry.getValue().getAsString());
                exportedTextures.addProperty(entry.getKey(), relative);
                if (DollTextureReference.isVanilla(relative) || !packedTextures.add(relative)) continue;
                Path texture = local && skinSlot.equals(entry.getKey())
                        ? source.resolve("skin.png") : source.resolve(relative);
                if (!Files.isRegularFile(texture)) {
                    throw new IOException("Missing texture " + relative);
                }
                addEntry(archive, "styles/" + style.id().path() + "/" + relative,
                        Files.readAllBytes(texture));
            }
            textures.entrySet().clear();
            for (var entry : exportedTextures.entrySet()) textures.add(entry.getKey(), entry.getValue());
            JsonObject pack = new JsonObject();
            pack.addProperty("format", 1);
            pack.addProperty("id", style.id().toString() + "_pack");
            DollStylePackMetadata metadata = style.packMetadata();
            pack.addProperty("name", metadata == null ? style.displayName() : metadata.displayName());
            pack.addProperty("author", metadata == null || metadata.author() == null
                    ? "Totem Doll" : metadata.author());
            if (metadata != null) {
                addNullable(pack, "license_name", metadata.licenseName());
                addNullable(pack, "license_summary", metadata.licenseSummary());
                addNullable(pack, "readme_name", metadata.readmeName());
                addNullable(pack, "readme_summary", metadata.readmeSummary());
            }
            JsonArray styles = new JsonArray();
            styles.add("styles/" + style.id().path() + "/style.json");
            pack.add("styles", styles);
            addEntry(archive, "pack.json", GSON.toJson(pack).getBytes(StandardCharsets.UTF_8));
            String base = "styles/" + style.id().path() + "/";
            addEntry(archive, base + "style.json", GSON.toJson(exportedStyle).getBytes(StandardCharsets.UTF_8));
            addEntry(archive, base + "models/geometry.json", Files.readAllBytes(geometryFile));
            if (animationFile != null) {
                addEntry(archive, base + "models/animations.json", Files.readAllBytes(animationFile));
            }
        }
    }

    private static Path sourceDirectory(DollStyle style) throws IOException {
        if (style.origin() == DollStyleOrigin.IMPORTED) {
            String storageKey = style.packMetadata() == null ? null : style.packMetadata().storageKey();
            if (storageKey == null || storageKey.isBlank()) storageKey = storageKeyFromSource(style.definitionSource());
            if (storageKey == null || storageKey.isBlank()) throw new IOException("Imported style has no storage key");
            Path imported = stylesDirectory.resolve("imported").normalize();
            Path pack = imported.resolve(storageKey).normalize();
            if (!pack.startsWith(imported) || !Files.isDirectory(pack)) throw new IOException("Imported style pack not found");
            Path source = sourceFromDefinition(pack, style.definitionSource(), storageKey);
            if (source != null) return source;
            try (var files = Files.walk(pack)) {
                for (Path file : files.filter(path -> path.getFileName().toString().equals("style.json")).toList()) {
                    JsonObject value = read(file);
                    if (value.has("id") && style.id().equals(DollResourceId.tryParse(value.get("id").getAsString()))) {
                        return file.getParent();
                    }
                }
            }
            throw new IOException("Imported style source not found");
        }
        Path source = stylesDirectory.resolve(style.id().path()).normalize();
        if (!source.startsWith(stylesDirectory) || !Files.isDirectory(source)) throw new IOException("Local style not found");
        return source;
    }

    private static Path sourceFromDefinition(Path pack, DollResourceId definition, String storageKey) {
        if (definition == null) return null;
        String marker = "styles/imported/";
        int markerStart = definition.path().indexOf(marker);
        if (markerStart < 0) return null;
        String relative = definition.path().substring(markerStart + marker.length());
        String prefix = storageKey + "/";
        if (!relative.startsWith(prefix)) return null;
        Path source = pack.resolve(relative.substring(prefix.length())).normalize().getParent();
        return source != null && source.startsWith(pack) && Files.isDirectory(source) ? source : null;
    }

    private static Path resolveModelFile(Path source, JsonObject model, String key) throws IOException {
        String relative = safeRelativeResource(safePath(model, key));
        Path file = source.resolve(relative).normalize();
        if (file.startsWith(source) && Files.isRegularFile(file)) return file;
        Path fallback = source.resolve(key + ".json").normalize();
        if (Files.isRegularFile(fallback)) return fallback;
        throw new IOException("Missing model " + relative);
    }

    private static String safeRelativeResource(String value) throws IOException {
        String path = value.replace('\\', '/');
        if (path.isBlank() || path.startsWith("/") || path.contains("..") || path.contains(":")) {
            throw new IOException("Invalid relative resource path");
        }
        return path;
    }

    private static void copyModelFile(Path root, JsonObject model, String key, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Files.copy(safeResolve(root, safePath(model, key)), target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static boolean hasPackManifest(Path root) {
        return Files.isRegularFile(root.resolve("pack.json")) || Files.isRegularFile(root.resolve("style.json"));
    }

    private static void validateImportedPack(Path target) throws IOException {
        if (!hasPackManifest(target)) {
            throw new IOException("Style pack has no style.json or pack.json");
        }

        Set<DollResourceId> ids = new HashSet<>();
        try (var files = Files.walk(target)) {
            for (Path styleFile : files
                    .filter(path -> path.getFileName().toString().equals("style.json"))
                    .toList()) {
                JsonObject style = read(styleFile);
                if (style == null || !style.has("id")) continue;
                DollResourceId id = DollResourceId.tryParse(style.get("id").getAsString());
                if (id == null) throw new IOException("Invalid style id in " + styleFile.getFileName());
                if (!ids.add(id) || DollStyles.contains(id) || importedStyleExists(id, target)) {
                    throw new IOException("Duplicate style id: " + id);
                }
            }
        }
    }

    private static boolean importedStyleExists(DollResourceId id, Path currentPack) throws IOException {
        Path imported = stylesDirectory.resolve("imported");
        if (!Files.isDirectory(imported)) return false;
        try (var packs = Files.list(imported)) {
            for (Path pack : packs.filter(Files::isDirectory).toList()) {
                if (pack.equals(currentPack)) continue;
                try (var files = Files.walk(pack)) {
                    for (Path styleFile : files
                            .filter(path -> path.getFileName().toString().equals("style.json"))
                            .toList()) {
                        JsonObject style = read(styleFile);
                        if (style != null && style.has("id")
                                && id.equals(DollResourceId.tryParse(style.get("id").getAsString()))) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }
    private static JsonObject read(Path path) throws IOException { return GSON.fromJson(Files.readString(path), JsonObject.class); }
    private static void write(Path path, JsonObject value) throws IOException { Files.createDirectories(path.getParent()); Files.writeString(path, GSON.toJson(value)); }
    private static String safePath(JsonObject object, String key) throws IOException { if (!object.has(key)) throw new IOException("Missing " + key); return object.get(key).getAsString(); }
    private static Path safeResolve(Path root, String value) throws IOException { Path path = root.resolve(value.replace('\\', '/')).normalize(); if (value.startsWith("/") || value.contains("..") || !path.startsWith(root.normalize())) throw new IOException("Invalid relative path"); return path; }
    private static void addEntry(ZipOutputStream zip, String name, byte[] data) throws IOException { zip.putNextEntry(new ZipEntry(name)); zip.write(data); zip.closeEntry(); }
    private static String uniqueKey(String value) { String base = safeName(value); Path path = stylesDirectory.resolve("imported").resolve(base); return Files.exists(path) ? base + "_" + UUID.randomUUID().toString().substring(0, 8) : base; }
    private static String safeName(String value) { String result = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "_"); return result.isBlank() ? "style" : result; }
    private static void copyTree(Path source, Path target) throws IOException { try (var files = Files.walk(source)) { for (Path file : files.toList()) { Path destination = target.resolve(source.relativize(file).toString()); if (Files.isDirectory(file)) Files.createDirectories(destination); else { Files.createDirectories(destination.getParent()); Files.copy(file, destination); } } } }
    private static void deleteTree(Path root) throws IOException { if (Files.exists(root)) try (var files = Files.walk(root)) { for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file); } }
    private StylePackStore() {}
}
