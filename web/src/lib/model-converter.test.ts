import { describe, expect, it } from "vitest";
import { convertModel, pngPath, vanillaPath } from "./model-converter.mjs";
import alex from "../../../tools/fixtures/alex-with-totem.java-model.json";
import steve from "../../../tools/fixtures/steve-with-totem.java-model.json";

const vanilla = "minecraft:textures/item/totem_of_undying.png";
const png = new Blob();
const inputs = new Map([["skin.png", png], ["accessory.png", png]]);

describe("model conversion", () => {
  it.each([alex, steve])("preserves skin UVs and both sides of the original totem plane", input => {
    const result = convertModel(input, {
      baseTexture: "0", textureOverrides: { 0: "skin.png", 1: vanilla }, inputs, skin: true
    });
    expect(result.style.textures).toEqual({ base: "textures/base.png", 1: vanilla });
    expect(result.style.skin?.target).toBe("base");
    expect(result.pngs.size).toBe(1);
    expect(result.geometry).toMatchObject({ display: input.display, bones: [{
      name: "root", cubes: [{
        origin: input.elements[12].from, size: [4, 4, 0],
        faces: { north: { uv: [0, 0, 16, 16], texture: "1" }, south: { uv: [0, 0, 16, 16], texture: "1" } }
      }],
      children: expect.arrayContaining([
        expect.objectContaining({ name: "head", cubes: expect.arrayContaining([
          expect.objectContaining({ faces: expect.objectContaining({ north: { uv: input.elements[0].faces.north.uv } }) })
        ]) }),
        expect.objectContaining({ name: "left_arm", children: expect.arrayContaining([
          expect.objectContaining({ rotation: [-22.5, 0, 0] })
        ]) })
      ])
    }] });
    const { bones } = result.geometry as { bones: { cubes: { faces: unknown }[] }[] };
    expect(Object.keys(bones[0].cubes[0].faces as object)).toEqual(["north", "south"]);
  });

  it("converts Java aliases and absent UVs without needing groups", () => {
    const result = convertModel({
      textures: { skin: "skin.png", alias: "#skin", prop: "minecraft:item/totem_of_undying" },
      elements: [{ from: [2, 3, 4], to: [6, 7, 8], faces: {
        north: { texture: "#alias" }, south: { texture: "#prop", uv: [0, 0, 16, 16] }
      } }]
    }, { inputs });
    expect(result.geometry).toMatchObject({ bones: [{ cubes: [{ faces: {
      north: { uv: [10, 9, 14, 13] },
      south: { uv: [0, 0, 16, 16], texture: "prop" }
    } }] }] });
    expect(result.style.textures.prop).toBe(vanilla);
  });

  it("converts bbmodel UUID/index textures, logical UV sizes and outliner animations", () => {
    const result = convertModel({
      resolution: { width: 64, height: 32 },
      textures: [
        { id: "0", uuid: "skin-id", relative_path: "skin.png" },
        { id: "1", uuid: "prop-id", uv_width: 32, uv_height: 16, source: "data:image/png;base64,iVBORw0KGgo=" }
      ],
      elements: [{ name: "Cube", uuid: "cube", type: "cube", from: [-4, 2, -2], to: [0, 6, 2], faces: {
        north: { texture: "skin-id", uv: [8, 4, 16, 8] },
        south: { texture: 1, uv: [0, 0, 32, 16], rotation: 90 },
        east: { texture: null }
      } }],
      groups: [{ uuid: "g", name: "arm", origin: [-3, 2, -2] }],
      outliner: [{ uuid: "g", children: ["cube"] }],
      animations: [{ name: "wave", length: 1, loop: "loop", animators: {
        g: { keyframes: [{ channel: "rotation", time: 0.5, data_points: [{ x: "30", y: "0", z: "0" }] }] }
      } }]
    }, { inputs });
    expect(result.geometry).toMatchObject({ bones: [{ name: "arm", pivot: [5, 2, 6], cubes: [{
      origin: [4, 2, 6],
      faces: { north: { uv: [2, 2, 4, 4] }, south: { uv: [0, 0, 16, 16], rotation: 90, texture: "1" } }
    }] }] });
    expect(result.pngs.size).toBe(2);
    expect(result.animations).toMatchObject({ animations: { wave: { length: 20, bones: { arm: {
      rotation: [{ time: 10, value: [30, 0, 0], interpolation: "linear" }]
    } } } } });
  });

  it("reports missing, cyclic and unsupported references", () => {
    const elements = [{ from: [0, 0, 0], to: [1, 1, 1], faces: { north: { texture: "#a" } } }];
    expect(() => convertModel({ elements, textures: { a: "#b", b: "#a" } })).toThrow(/Cyclic/);
    expect(() => convertModel({ elements, textures: { a: "#b" } })).toThrow(/Unknown texture/);
    expect(() => convertModel({ elements, textures: { a: "missing.png" } })).toThrow(/Missing PNG/);
    expect(() => convertModel({ parent: "minecraft:item/generated", elements })).toThrow(/inheritance/);
    expect(pngPath("../escape.png")).toBe(false);
    expect(pngPath("C:/absolute.png")).toBe(false);
    expect(vanillaPath("minecraft:textures/../escape.png")).toBe(false);
    expect(vanillaPath(vanilla)).toBe(true);
  });
});
