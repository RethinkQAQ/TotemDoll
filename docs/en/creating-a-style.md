# Creating a Totem Doll Style

Copy `style-template/`, then edit the pack metadata, style metadata, model, and textures. Use a namespace you control, such as `author_name:my_doll`.

## Static mesh models

Use Blockbench's Minecraft Java Item/Block format, then export it through the Totem Doll converter as `models/geometry.json`. Static and animated styles share the same mesh format; static styles simply omit the animation file.

## Bone models and animations

The `.bbmodel` file is an editing source; the game does not read it directly. Convert it into `geometry.json`, `animations.json`, and `style.json` using the repository converter:

```powershell
.\tools\convert-bbmodel.ps1 -InputFile .\model.bbmodel -OutputDirectory .\styles\my_style -StyleId author:my_style
```

The script requires Node.js. The workshop's converter uses the same code in the browser and downloads an importable ZIP. Both accept Minecraft Java model JSON and Blockbench cube projects using per-face UVs. Java UVs are preserved, while Blockbench UVs are scaled from their logical texture dimensions. Embedded PNGs are extracted; supply external PNGs at their relative paths or explicitly map texture IDs:

```powershell
.\tools\convert-bbmodel.ps1 -InputFile .\model.json -OutputDirectory .\styles\my_style -StyleId author:my_style -BaseTexture 0 -Skin -TextureOverride @('0=.\skin.png', '1=minecraft:textures/item/totem_of_undying.png')
```

Inherited Java models, arbitrary meshes, and Blockbench box UVs aren't supported by this converter. Flatten inheritance and use cubes with explicit face UVs. Non-looping animations default to manual triggers, which can be edited in `style.json`.

See [Blockbench animation workflow](blockbench-animation.md) for bone names, transforms, interpolation, and triggers.

## Publishing

The ZIP root should contain either `pack.json` or `style.json`. The mod also accepts a ZIP with one outer directory.

Before publishing, test the inventory, first-person and third-person views, dropped items, item frames, transparency, second-layer skin geometry, and both Fabric and NeoForge.
