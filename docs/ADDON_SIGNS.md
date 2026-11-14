# CRT 导视标志追加包接口（signs / addon packs）

本 mod 的导视标志不再依赖单一 `crt_signs.json`，而是按「内置基础图标 + 可替换的 JSON 定义」加载。
资源包 / 追加包可以新增或覆盖标志，编辑器会**动态**读取当前已加载的标志列表。

## 1. 标志来源与合并顺序

| 顺序 | 位置 | 说明 |
| --- | --- | --- |
| 1 | **代码内置**（`CRTBuiltInSignIcons`） | 27 个基础图标（箭头、cross/check、线路/设施/出口图标）。即使删掉所有 JSON 也仍然可用，编辑器左侧方向/设施图标靠它们工作。 |
| 2 | `assets/nanbin/crt_signs.json` | 本 mod 原来的主定义文件（可被资源包覆盖/追加，多包会合并）。现在只包含「图标+文字」的文字牌定义。 |
| 3 | `assets/nanbin/signs.json` | 旧文件名，重命名前的追加包继续兼容。 |
| 4 | `assets/<任意命名空间>/crt_signs/*.json` | **推荐的追加包格式**：每个追加包放自己的文件，互不覆盖。 |

同一 `id` 后加载的会覆盖先加载的（可以借此替换内置图标贴图），不同 `id` 会全部合并。
目录追加包里的标志如果不写 `whitelist`，默认按 `["crt"]` 处理，方便第三方直接使用；
旧单文件（`crt_signs.json` / `signs.json`）仍保持严格语义：必须显式声明 `"whitelist": ["crt"]` 才会出现在 CRT 类导视上。

## 2. 追加包 JSON 格式

```json
{
  "signs": [
    {
      "id": "yourpack_escalator_big",
      "textureResource": "yourpack:textures/block/sign/escalator_big",
      "whitelist": ["crt"],
      "small": true,
      "customText": "大扶梯",
      "backgroundColor": "#FFFFFF",
      "flipTexture": false
    }
  ]
}
```

字段说明：

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 全局唯一标志 id；建议带自己的前缀。编辑器里 icon 元素保存的就是这个 id。 |
| `textureResource` | 是 | 贴图资源 id（`namespace:textures/...`），贴图放在追加包自己的命名空间下即可。 |
| `whitelist` | 目录包可省 | CRT 类导视启用列表；目录包省略时默认 `["crt"]`。 |
| `small` | 否 | 是否按小图标排版（旧格子渲染用；布局渲染会自动适配：图标缩到 0.75 行高）。 |
| `customText` | 否 | 显示名（会出现在编辑器追加包分类的卡片标题）；**非空表示这是「图标 + 文字」牌**：中英文用 `\|` 分隔，编辑器会把文字一并拆成单独的文字元素（见 §3）。 |
| `backgroundColor` / `flipTexture` / `flipCustomText` | 否 | 与 MTR SignResource 字段一致。`flipCustomText` 只影响文字在图标左/右。 |
| `textColor` / `textSize` / `textBold` | 否 | 本 mod 的旧格子文字样式；布局渲染只沿用 `textColor` / `textBold`（字号由行高决定）。 |

推荐目录：

```
your_pack/
└── assets/
    └── yourpack/
        ├── lang/zh_cn.json
        ├── textures/block/sign/escalator_big.png
        └── crt_signs/
            └── signs.json      ← 上面格式，可拆成多个文件
```

## 3. 编辑器中的表现

- **CRT 预设分类**：只显示当前真实的 `crt_signs.json` 里存在、且属于「图标+文字」预设列表的标志；删掉 `crt_signs.json` 后该分类自动隐藏，不会出现空卡片。把文件放回来（或由追加包提供同 id 定义）就会重新出现。
- **追加包标志分类**：自动列出所有「来自 JSON、且不属于内置图标 / 预设」的 id，按 `customText` 或美化后的 id 显示。
- **带文字的标志会拆成两个元素**：`customText` 非空的标志（旧格子渲染里是「贴图 + 旁边两行文字」）在点选 / 拖入画布时会生成
  `ICON`（`icon = 标志 id`，`small` 时缩到 0.75 行高并居中、保留标志底色）+ `BILINGUAL_TEXT`
  （`customText` 按 `|` 拆成中/英两行，文字颜色按底色明暗取黑/白，`flipCustomText` 时文字排在图标左侧）。
  这样文字是可编辑、可单独移动、随行高等比缩放的元素，不会像旧版那样在布局编辑器里丢失文字。
  旧存档的格子数据在自动转布局时也走同一套拆分（`CRTSignLegacyImporter`）。
- 世界渲染与预览共用同一套贴图缓存。
- 数据绑定类特殊标志（`crt_route_name*`、`crt_route_number*`、`crt_station_name*`、`nanbin_custom_text*`）不参与拆分——
  它们的 `customText` 只是占位，真正内容来自 MTR 数据 / 编辑器内输入。
- **纯图标标志（`customText` 为空）的底色**：生成 `ICON` 元素时元素本身不带底色，但渲染时（编辑器预览、画布、世界渲染、
  左栏缩略图）会自动回退到 signs.json 里该标志的 `backgroundColor`——例如灰底白图标的 `*_gray` 标志
  （`backgroundColor: "#6C6D70"`）会自动铺灰底，白图标在浅色卡片/牌面上不会消失；元素自身设置了 `backgroundColor`
  时以元素值为准。

![图标标志底色：修正前后](icon_sign_background.png)
- 新增标志会在下一次资源重载（F3+T / 打开资源包界面应用）后进入注册表；重新打开编辑器即可看到新分类。

## 4. 清空 `crt_signs.json` 时

- 27 个内置基础图标（方向箭头、设施、线路、出口等）继续可用；
- 49 个「图标+文字」预设分类隐藏（因为定义不存在）；
- 追加包仍然可以通过上面的目录格式提供任意标志；
- 旧存档 `signIds` 渲染仍然通过注册表查询缓存工作。

## 5. 相关代码

- 加载：`client/CRTRailwaySignEditor/legacy/CRTSignRegistry#reload`
- 内置图标：`client/CRTRailwaySignEditor/legacy/CRTBuiltInSignIcons`
- 「图标 + 文字」标志 → 图标元素 + 双语文字元素：`client/CRTRailwaySignEditor/legacy/CRTSignWithText`
  （`customText` 的 `|` 拆分、small/flip/底色/文字颜色都在这里）
- 旧格子数据 → 布局时的同款拆分：`CRTSignLegacyImporter#convertCellInto`
- 编辑器调色板点选 / 拖放：`CRTSignEditorScreen#createPaletteElements`
- 编辑器动态分类：`client/Screen/CRTSignEditorScreen#buildElementsTab`
- 预设过滤：`CRTPresetCatalog`（仅当注册表里存在对应 id 时显示）

## 6. 用资源包覆盖字体（无需改 jar）

字体**优先从资源包加载**：`CustomFontTextureCache` 先查 `assets/nanbin/font/`（资源包里同名文件即可覆盖），
资源包里没有时回退到 mod 自带字体。所以只要做一个资源包放下替换字体即可：

```
your_pack/
└── assets/
    └── nanbin/
        └── font/
            ├── sourcehansanshwsc_regular.otf   ← 中文常规
            ├── sourcehansanssc_bold.otf        ← 中文加粗
            ├── sourcesans3_regular.ttf         ← 英文/数字常规
            └── sourcesans3_semibold.ttf        ← 英文/数字加粗
```

- **只放想替换的那几个槽位即可**，其余自动回退到 mod 自带字体；
- 文件名必须完全一致（槽位固定）；格式为 TTF / OTF（Java AWT 可解析，不支持 WOFF）；
- 放好后按 **F3+T**（或应用资源包）即生效：会清空字体、文本量测、布局文字贴图、烘焙贴图缓存并重新加载；
- 字号比例会按**新字体的墨区**自动重算（仍严格符合标准表一的比例关系，见
  [TEXT_STYLE_STANDARD_CHECK.md](TEXT_STYLE_STANDARD_CHECK.md)）；
- 日志会打印 `Font [SOURCE_HAN_REGULAR] loaded from resource pack: nanbin:font/...`，可用于确认资源包字体确实生效。
