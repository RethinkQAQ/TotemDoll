# 制作 Totem Doll 样式

## 从模板开始

复制仓库中的 `style-template/`，然后修改：

1. `pack.json` 的包 ID、名称和作者。
2. `style.json` 的样式 ID 和名称。
3. `models/` 中的模型。
4. `textures/` 中的 PNG。

ID 建议使用自己的命名空间，例如 `author_name:my_doll`。

## 静态 Mesh 模型

使用 Blockbench 创建 Minecraft Java Item/Block 模型，并通过转换工具导出为 `models/geometry.json`。静态模型与动画模型使用同一套 mesh 格式，只是没有动画文件。

`style.json` 中使用逻辑纹理槽：

```json
{
  "textures": {
    "base": "textures/base.png"
  }
}
```

运行时会把包内相对纹理解析为当前样式的资源路径。

## 骨骼和动作模型

Blockbench 的 `.bbmodel` 是编辑源文件，游戏不会直接读取。使用：

```powershell
.\tools\convert-bbmodel.ps1 -InputFile .\model.bbmodel -OutputDirectory .\styles\my_style -StyleId author:my_style
```

转换器需要 Node.js，也可以在工坊的「转换」页使用，无需安装 Node.js。支持 Minecraft Java 模型 JSON，以及采用逐面 UV 的 Blockbench cube 项目。Java UV 原样保留；Blockbench UV 按各纹理的逻辑尺寸换算。内嵌 PNG 会解包，外部 PNG 可放在模型指定的相对位置，或用 `-TextureOverride` 明确指定。网页可以直接选取 PNG 和填写同样的映射。

```powershell
.\tools\convert-bbmodel.ps1 -InputFile .\model.json -OutputDirectory .\styles\my_style -StyleId author:my_style -BaseTexture 0 -Skin -TextureOverride @('0=.\skin.png', '1=minecraft:textures/item/totem_of_undying.png')
```

不支持直接转换继承的 Java 模型、任意网格和带 box UV 的 Blockbench cube；先展开继承、转换成 cube 并改用逐面 UV。非循环动画默认生成为手动动作，可在 `style.json` 中调整触发规则。

转换后检查 `models/geometry.json`、`models/animations.json` 和 `style.json`。详细骨骼与触发规则见 [Blockbench 动画工作流](blockbench-animation.md)。

## 发布

ZIP 的第一层应直接是 `pack.json` 或 `style.json`。模组也接受外层只有一个同名文件夹的常见 ZIP。

发布前至少测试：

- 物品栏和配置界面预览。
- 第一、第三人称手持。
- 掉落物和展示框。
- 图腾激活动画。
- 透明纹理和第二层皮肤。
- Fabric 与 NeoForge。

