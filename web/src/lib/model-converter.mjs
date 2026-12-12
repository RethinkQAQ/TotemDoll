const directions = ["down", "up", "north", "south", "west", "east"];
const xyz = (value, fallback = [0, 0, 0]) => {
  const result = value ?? fallback;
  if (!Array.isArray(result) || result.length !== 3 || !result.every(Number.isFinite))
    throw new Error("Expected a finite three-component vector");
  return result;
};
const slug = (value) => String(value).toLowerCase().replace(/[^a-z0-9_-]+/g, "_").replace(/^_+|_+$/g, "");
const pngPath = (value) => typeof value === "string" && /^[a-z0-9_./-]+\.png$/.test(value)
  && !value.startsWith("/") && !value.includes("..") && value.split("/").every(part => part && part !== ".");
const vanillaPath = (value) => typeof value === "string" && value.startsWith("minecraft:textures/") && pngPath(value.slice(10));
export { pngPath, vanillaPath };

function defaultUv(face, [x, y, z], [X, Y, Z]) {
  switch (face) {
    case "down": return [x, 16 - Z, X, 16 - z];
    case "up": return [x, z, X, Z];
    case "north": return [16 - X, 16 - Y, 16 - x, 16 - y];
    case "south": return [x, 16 - Y, X, 16 - y];
    case "west": return [z, 16 - Y, Z, 16 - y];
    case "east": return [16 - Z, 16 - Y, 16 - z, 16 - y];
  }
}

export function convertModel(project, options = {}) {
  const input = project.geometry ?? project;
  const java = !Array.isArray(input.textures);
  if (input.parent || input.overrides) throw new Error("Model inheritance and overrides are not supported");
  if (!Array.isArray(input.elements)) throw new Error("Model has no elements array");
  const materials = new Map();
  const pngs = new Map();
  const textureOverrides = new Map(Object.entries(options.textureOverrides ?? {}));
  const inputs = options.inputs ?? new Map();
  const warnings = new Set();
  const groups = new Map((project.groups ?? input.groups ?? []).filter(group => group.uuid).map(group => [group.uuid, group]));
  const elementIds = new Map(input.elements.map((element, index) => [element.uuid, index]).filter(([uuid]) => uuid));
  const offset = java ? 0 : 8;
  const position = (value) => {
    const [x, y, z] = xyz(value);
    return [x + offset, y, z + offset];
  };
  const names = new Set();
  const boneByUuid = new Map();
  const converted = new Set();
  const getTexture = (reference, chain = []) => {
    if (java) {
      if (typeof reference !== "string" || !reference.startsWith("#")) throw new Error(`Invalid Java face texture: ${reference}`);
      const key = reference.slice(1);
      if (chain.includes(key)) throw new Error(`Cyclic texture alias: ${[...chain, key].join(" -> ")}`);
      const value = Object.hasOwn(input.textures ?? {}, key) ? input.textures[key] : null;
      if (typeof value !== "string") throw new Error(`Unknown texture #${key}`);
      return value.startsWith("#") ? getTexture(value, [...chain, key]) : { key, value, uv: [16, 16] };
    }
    const byIndex = Number.isInteger(reference) ? input.textures[reference] : undefined;
    const texture = byIndex ?? input.textures.find(entry => entry.uuid === reference || entry.id === reference);
    if (!texture) throw new Error(`Unknown Blockbench texture: ${reference}`);
    const key = String(texture.id ?? input.textures.indexOf(texture));
    const width = texture.uv_width ?? input.resolution?.width;
    const height = texture.uv_height ?? input.resolution?.height;
    if (![width, height].every(n => Number.isFinite(n) && n > 0)) throw new Error(`Missing UV dimensions for texture ${key}`);
    return { key, uuid: texture.uuid, value: texture.relative_path ?? texture.path ?? texture.name,
      source: texture.source, uv: [width, height] };
  };
  const material = (texture, reference) => {
    if (materials.has(texture.key)) return materials.get(texture.key);
    const override = textureOverrides.get(texture.key) ?? textureOverrides.get(texture.uuid)
      ?? textureOverrides.get(String(reference).replace(/^#/, ""));
    const selectedBase = options.baseTexture;
    const isBase = selectedBase == null ? materials.size === 0
      : [texture.key, texture.uuid, String(reference).replace(/^#/, "")].includes(selectedBase);
    const label = slug(texture.key) || "texture";
    let slot = isBase ? "base" : label === "base" ? "texture_base" : label;
    for (let n = 2; [...materials.values()].some(entry => entry.slot === slot); n++) slot = `${label}_${n}`;
    let path = override ?? texture.value;
    const basename = typeof path === "string" ? path.split(/[\\/]/).at(-1) : null;
    const supplied = inputs.get(path) ?? inputs.get(basename);
    if (supplied || (!override && typeof texture.source === "string" && texture.source.startsWith("data:image/png;base64,"))) {
      path = `textures/${slot}.png`;
      pngs.set(path, supplied ?? texture.source);
    } else if (java && typeof path === "string" && /^(?:minecraft:)?(?:item|block|entity)\/[a-z0-9_./-]+$/.test(path)) {
      path = `minecraft:textures/${path.replace(/^minecraft:/, "").replace(/\.png$/, "")}.png`;
    }
    if (!pngs.has(path) && !vanillaPath(path)) throw new Error(`Missing PNG for texture ${texture.key}: ${path ?? "(no path)"}`);
    const result = { slot, path };
    materials.set(texture.key, result);
    return result;
  };
  const uniqueBone = (name, uuid) => {
    if (!name || names.has(name)) throw new Error(`Missing or duplicate bone name: ${name}`);
    names.add(name);
    if (uuid) boneByUuid.set(uuid, name);
    return name;
  };
  const convertElement = (index, bone) => {
    if (converted.has(index)) throw new Error(`Element ${index} appears in more than one group`);
    converted.add(index);
    const element = input.elements[index];
    if (!element || (element.type && element.type !== "cube"))
      throw new Error(`Unsupported element ${element?.name ?? index}: only cubes are supported`);
    if (element.rescale || element.rotation?.rescale || element.inflate)
      throw new Error(`Unsupported rescale/inflate on ${element.name ?? index}`);
    if (!java && (element.box_uv ?? project.meta?.box_uv) && !Object.values(element.faces ?? {}).some(face => Array.isArray(face.uv)))
      throw new Error(`Switch ${element.name ?? index} to per-face UV before export`);
    const from = position(element.from);
    const to = position(element.to);
    const size = to.map((n, axis) => n - from[axis]);
    if (size.some(n => n < 0)) throw new Error(`Negative cube size on ${element.name ?? index}`);
    const faces = {};
    for (const direction of directions) {
      const face = element.faces?.[direction];
      if (!face || face.enabled === false || face.texture === null || face.texture === false) continue;
      if (!java && face.texture === undefined) continue;
      const normal = ({ west: 0, east: 0, up: 1, down: 1, north: 2, south: 2 })[direction];
      if (size.some((length, axis) => axis !== normal && length === 0)) continue;
      if (face.tintindex >= 0 || face.cullface) warnings.add("Java tintindex and cullface are not applied to doll meshes.");
      const texture = getTexture(face.texture);
      const { slot } = material(texture, face.texture);
      const uv = face.uv ?? (java ? defaultUv(direction, from, to) : null);
      const rotation = face.rotation ?? 0;
      if (!Array.isArray(uv) || uv.length !== 4 || !uv.every(Number.isFinite)
          || !Number.isInteger(rotation) || rotation % 90 !== 0) throw new Error(`Invalid UV on ${element.name ?? index}.${direction}`);
      faces[direction] = { uv: uv.map((n, axis) => n * 16 / texture.uv[axis % 2]),
        ...(rotation ? { rotation } : {}), ...(slot !== "base" ? { texture: slot } : {}) };
    }
    if (!Object.keys(faces).length) return;
    const cube = { origin: from, size, faces };
    const transform = element.rotation;
    let rotation = xyz(undefined);
    if (java && transform) {
      if (!["x", "y", "z"].includes(transform.axis) || !Number.isFinite(transform.angle))
        throw new Error(`Invalid element rotation on ${element.name ?? index}`);
      rotation["xyz".indexOf(transform.axis)] = transform.angle;
    } else if (!java) rotation = xyz(transform);
    if (rotation.some(Boolean)) {
      let name = `${bone.name}__cube_${index}`;
      while (names.has(name)) name += "_";
      bone.children.push({ name: uniqueBone(name), pivot: position(java ? transform.origin : element.origin),
        rotation, cubes: [cube], children: [] });
    } else bone.cubes.push(cube);
  };
  const makeBone = (group, active = new Set()) => {
    const data = groups.get(group.uuid) ?? group;
    if (active.has(data)) throw new Error("Cyclic bone hierarchy");
    const name = uniqueBone(data.name, data.uuid);
    const bone = { name, pivot: position(data.origin), rotation: java ? [0, 0, 0] : xyz(data.rotation),
      cubes: [], children: [] };
    const next = new Set([...active, data]);
    for (const child of group.children ?? data.children ?? []) {
      if (child && typeof child === "object") bone.children.push(makeBone(child, next));
      else if (groups.has(child)) bone.children.push(makeBone(groups.get(child), next));
      else {
        const index = Number.isInteger(child) ? child : elementIds.get(child);
        if (index == null) throw new Error(`Unknown element or group: ${child}`);
        convertElement(index, bone);
      }
    }
    return bone;
  };
  const hierarchy = project.outliner ?? input.outliner ?? (java || !groups.size ? input.groups : []) ?? [];
  const bones = hierarchy.filter(child => child && typeof child === "object" || groups.has(child))
    .map(child => makeBone(groups.get(child) ?? child));
  const loose = input.elements.map((_, index) => index).filter(index => !converted.has(index));
  if (loose.length) {
    let name = "root";
    while (names.has(name)) name += "_";
    const root = { name: uniqueBone(name), pivot: position(), rotation: [0, 0, 0], cubes: [], children: [] };
    for (const index of loose) convertElement(index, root);
    bones.push(root);
  }
  if (!materials.size) throw new Error("No textured faces to convert");
  const textures = Object.fromEntries([...materials.values()].map(({ slot, path }) => [slot, path]));
  if (!textures.base) throw new Error(`Selected base texture is not used: ${options.baseTexture}`);
  const animations = {};
  for (const item of project.animations ?? []) {
    if (!item.name || Object.hasOwn(animations, item.name)) throw new Error(`Invalid animation name: ${item.name}`);
    const timelines = {};
    for (const [uuid, animator] of Object.entries(item.animators ?? {})) {
      const name = boneByUuid.get(uuid) ?? animator.name;
      if (!names.has(name)) {
        if (animator.keyframes?.length) warnings.add(`Skipped animation channel on unknown bone: ${name ?? uuid}`);
        continue;
      }
      const channels = {};
      for (const channel of ["rotation", "position", "scale"]) {
        const frames = (animator.keyframes ?? []).filter(key => key.channel === channel).map(key => {
          const point = key.data_points?.[0];
          const value = xyz(["x", "y", "z"].map(axis => {
            const component = point?.[axis];
            if (component == null || component === "") return channel === "scale" ? 1 : 0;
            return typeof component === "boolean" ? NaN : Number(component);
          }));
          const interpolation = key.interpolation ?? "linear";
          if (!["linear", "step", "smooth"].includes(interpolation))
            throw new Error(`Unsupported interpolation ${interpolation} in ${item.name}`);
          if (!Number.isFinite(key.time) || key.time < 0) throw new Error(`Invalid keyframe time in ${item.name}`);
          return { time: key.time * 20, value, interpolation };
        }).sort((a, b) => a.time - b.time);
        if (frames.length) channels[channel] = frames;
      }
      if (Object.keys(channels).length) Object.defineProperty(timelines, name, { value: channels, enumerable: true });
    }
    if (item.length != null && (!Number.isFinite(item.length) || item.length < 0))
      throw new Error(`Invalid animation length: ${item.name}`);
    const length = Math.max(1, Math.round((item.length ?? 0) * 20),
      ...Object.values(timelines).flatMap(channels => Object.values(channels).flatMap(frames => frames.map(frame => Math.ceil(frame.time)))));
    Object.defineProperty(animations, item.name, { value: { loop: item.loop === "loop", length, bones: timelines }, enumerable: true });
  }
  const hasAnimations = Object.keys(animations).length > 0;
  const style = {
    format: 3, id: options.id ?? "example:my_doll", name: options.name ?? "My Totem Doll",
    model: { type: "mesh", geometry: "models/geometry.json", ...(hasAnimations ? { animations: "models/animations.json" } : {}) },
    textures,
    ...(options.skin ? { skin: { supported: true, format: "minecraft_64x64", target: "base", mapping: "minecraft_player" } } : {}),
    features: { animations: hasAnimations, dynamic_textures: false },
    ...(hasAnimations ? { animations: Object.fromEntries(Object.entries(animations).map(([name, animation]) => [name,
      { animation: name, trigger: animation.loop ? "loop" : "manual", priority: 20 }])) } : {})
  };
  return { style, geometry: { format: 1, texture_width: 64, texture_height: 64, display: input.display ?? {}, bones },
    animations: hasAnimations ? { format: 1, animations } : null, pngs, warnings: [...warnings] };
}
