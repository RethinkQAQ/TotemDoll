import { mkdir, readFile, writeFile } from "node:fs/promises";
import { basename, dirname, resolve } from "node:path";
import { parseArgs } from "node:util";
import { convertModel } from "../web/src/lib/model-converter.mjs";

const { values, positionals } = parseArgs({
  allowPositionals: true,
  options: {
    id: { type: "string" }, name: { type: "string" }, base: { type: "string" },
    skin: { type: "boolean" }, texture: { type: "string", multiple: true },
    "base-output": { type: "string" }
  }
});
try {
  if (positionals.length !== 2) throw new Error("Usage: node tools/convert-model.mjs INPUT OUTPUT [--base SLOT] [--texture SLOT=PNG_OR_MINECRAFT_ID] [--skin]");
  const [input, output] = positionals;
  const model = JSON.parse((await readFile(input, "utf8")).replace(/^\uFEFF/, ""));
  const inputs = new Map();
  const overrides = Object.create(null);
  for (const setting of values.texture ?? []) {
    const split = setting.indexOf("=");
    if (split < 1) throw new Error(`Expected --texture SLOT=VALUE: ${setting}`);
    const key = setting.slice(0, split);
    const value = setting.slice(split + 1);
    overrides[key] = value;
    if (!value.startsWith("minecraft:")) inputs.set(value, await readFile(value));
  }
  // Auto-load only texture paths relative to the input; never read absolute paths embedded in a project.
  const source = model.geometry ?? model;
  const paths = Array.isArray(source.textures)
    ? source.textures.map(texture => texture.relative_path ?? texture.path ?? texture.name)
    : Object.values(source.textures ?? {});
  for (const path of paths) {
    if (typeof path !== "string" || !/^[\w./-]+\.png$/i.test(path)
        || path.startsWith("/") || path.split("/").includes("..") || inputs.has(path)) continue;
    try { inputs.set(path, await readFile(resolve(dirname(input), path))); }
    catch (error) { if (error.code !== "ENOENT") throw error; }
  }
  const result = convertModel(model, {
    id: values.id, name: values.name, baseTexture: values.base, skin: values.skin,
    textureOverrides: overrides, inputs
  });
  if (values["base-output"] && values["base-output"] !== "textures/base.png" && result.pngs.has("textures/base.png")) {
    const path = values["base-output"];
    if (resolve(output, path) === resolve(output) || !/^[a-z0-9_./-]+\.png$/.test(path)
        || path.includes("..") || path.startsWith("/") || result.pngs.has(path)) throw new Error("Invalid base output path");
    result.pngs.set(path, result.pngs.get("textures/base.png"));
    result.pngs.delete("textures/base.png");
    result.style.textures.base = path;
  }
  const sources = new Map([
    ["style.json", result.style],
    ["models/geometry.json", result.geometry],
    ...(result.animations ? [["models/animations.json", result.animations]] : [])
  ]);
  for (const [path, asset] of result.pngs) {
    const data = typeof asset === "string" ? Buffer.from(asset.split(",")[1], "base64") : asset;
    const signature = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
    if (!data.subarray(0, 8).equals(signature)) throw new Error(`Invalid PNG: ${basename(path)}`);
    sources.set(path, data);
  }
  for (const [path, value] of sources) {
    const target = resolve(output, path);
    await mkdir(dirname(target), { recursive: true });
    await writeFile(target, Buffer.isBuffer(value) ? value : JSON.stringify(value, null, 2) + "\n");
  }
  result.warnings.forEach(warning => console.warn(warning));
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
