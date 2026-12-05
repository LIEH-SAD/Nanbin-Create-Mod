# CRT 导视牌编辑器 UI 改版：直角 + 纯图标 + 图片图标（多语言安全）

> 改动范围：`common/src/main/java/com/Nanbin/client/Screen/CRTSignEditorScreen.java`、
> `common/.../CRTRailwaySignEditor/editor/CRTEditorWidgets.java`、`CRTEditorTheme.java`、
> 新增 `CRTEditorIcons.java`、新增 `assets/nanbin/textures/gui/editor_icons.png`、
> 9 个语言文件各新增 9 条文案键。
>
> 编译验证：`.\gradlew.bat :fabric:compileJava --configure-on-demand --offline --console=plain` → BUILD SUCCESSFUL。

## 1. 直角化（去圆角）

编辑器原本照搬网页版 CRT-Sign-Web-Editor 的 8px 圆角，在 MC 里用「横向 1px 条带」近似，
既模糊又和原版界面风格不一致。改版后整个界面统一为直角：

- `CRTEditorWidgets.RADIUS / RADIUS_SMALL` 固定为 `0`；
- 所有 `Ctx.fillRound(...)` / `fillRoundBordered(...)` 的底层 `roundRectPieces(...)` 直接画普通矩形，
  **半径参数保留但不再参与形状计算**，因此既有散落的字面量（`2.0F`、`3.0F`、`6.0F`、`7.0F`、`9.0F`…）
  全部自动变直角，不需要逐个改调用点；
- 后描边仍是「外框 1px + 内嵌填充」，直角下边框依旧清晰。

以后要恢复圆角，只需要改 `roundRectPieces` 一处实现 + 两个常量。

## 2. 左栏改为纯图标面板

左栏「元素」页签原来每张卡片是「缩略图 + 元素名称」，并且按「方向指示 / 标识与文字 / 图标与间隔 /
CRT 预设 / 追加包标志」分 5 组带分类标题。改版后：

- **删除分类标题**（`addPaletteHeader` 与其高度常量一并移除，组间只留 8px 留白）；
- **删除卡片名称文字**，卡片区域全部让给真实烘焙缩略图（`h - 6`）；名称只保留在 tooltip
  （`gui.nanbin.crt_editor.card.tip`），tooltip 会按屏幕宽度裁剪；
- 缩略图烘焙失败时的回退示意图也去掉了中英文标签，只画几何色块 + 阿拉伯数字
  （数字跨语言通用）——回退图不再随语言变化；
- **缩略图底板按元素颜色自适应**：左栏卡片与右栏图标选择器的底色跟随主题，而烘焙缩略图是透明底，
  黑字/黑图标在深色卡片上、白字/浅色元素在浅色卡片上都会糊掉。现在每个卡片先画一块
  「与内容明暗相反」的中性底板（`drawThumbBackdrop`：内容偏亮→深底 `#39424F`，偏暗→浅底 `#E9ECF1`），
  再叠烘焙缩略图，深浅两种主题下都能看清；元素自带背景色时以背景色判断明暗；

![左栏缩略图底板：修正前后](palette_thumb_backdrop.png)
- 右栏「图标选择器」同样不再显示字符图标/名称：卡片只画烘焙缩略图，tooltip 用稳定的 `iconId`。

由于卡片位置与尺寸不再依赖文字，**任何语言下左栏布局完全一致**。

## 3. 操作图标改为 GUI 图片（替代文字/汉字字形）

原来大量「图标」是文字字形，其中还夹着汉字（浮动工具条的「复」、行控件的「色」、
预设色块的「线/文/大/双/小/入/出/讯/图/箭/空」），换语言就会失效或缺字。
改版新增一张图标图集，所有操作类图标都用图片绘制。

### 3.1 图集规格

- 文件：`common/src/main/resources/assets/nanbin/textures/gui/editor_icons.png`
- 512×512、RGBA、32×32 格、每格 16×16、行优先：
  `cellIndex = iconIndex * 8 + variantIndex`，`col = cellIndex % 32`，`row = cellIndex / 32`。
- 变体（`variantIndex`）：
  `0` 浅色普通 `#6B7684`、`1` 浅色强调 `#2563EB`、`2` 浅色禁用 `#B4BCC7`、`3` 浅色危险 `#DC2626`、
  `4` 深色普通 `#9BA6B5`、`5` 深色强调 `#3B82F6`、`6` 深色禁用 `#6B7684`、`7` 深色危险 `#EF4444`。
  颜色与 `CRTEditorTheme` token 对齐；**在资源里预着色**，运行时不需要
  `RenderSystem.setShaderColor` 染色（避免污染同一批次的其它矩形）。
- 图标清单（32 个，顺序即 `CRTEditorIcons.Icon` 枚举顺序）：
  UNDO、REDO、CLOSE、CHEVRON_LEFT、CHEVRON_RIGHT、CHEVRON_DOWN、ZOOM_IN、ZOOM_OUT、
  COPY、CUT、PASTE、DELETE、MOVE_LEFT、MOVE_RIGHT、ROW_UP、ROW_DOWN、ROW_COLOR、DRAG_HANDLE、
  SELECT_ALL、ADD_ROW、BOARD_COPY、BOARD_PASTE、BOARD_CLEAR、NONE、ARROW_UP、ARROW_DOWN、
  ARROW_LEFT、ARROW_RIGHT、ARROW_LEFT_UP、ARROW_RIGHT_UP、ARROW_LEFT_DOWN、ARROW_RIGHT_DOWN。
- **必须是像素画（实机踩过的坑）**：MC 的 GUI 按整数 GUI scale 用最近邻放大，如果图集是「超采样 + 抗锯齿」
  的矢量风，半透明边缘在 3×/4× 下会变成一块块发脏的方块，且图案填满格子会显得又粗又糊。
  因此图标规则固定为：**alpha 只有 0/255（二值）**、**直接在 16×16 上画、不缩放不做抗锯齿**、
  **内容外接框 8~12px 且居中（四周 ≥2px 透明边距）**、**1px 细线 + 2px 主轮廓**、斜线不用 `width>1`。

### 3.2 生成与校验

```bash
python tools/gen_editor_icons.py
```

- 纯 Pillow，无网络依赖；在 16×16 的 `L` 画布上用整数坐标直接画（矩形/1px 线/多边形），
  按 bbox 整数居中后按变体预着色（`putalpha` 二值 mask，不产生半透明）。
- 脚本会同时输出预览 `docs/editor_icons_preview.png`：**左白底 / 右深色按钮底（#2C3440）两栏、4 倍最近邻**，
  与游戏里 GUI scale 3~4 的观感一致。
- 脚本内置断言：512×512 RGBA、alpha ⊂ {0,255}、0..255 号格全部非空、256 以后全透明、
  每图标 bbox ∈ [8,12] 且边距 ≥2、变体色逐格比对、两次运行字节一致。
- **新增/调整图标时**：先改脚本里的图标顺序，再同步 `CRTEditorIcons.Icon` 枚举顺序（两者必须一致）。

### 3.2.1 图标与控件的尺寸配比

图标固定按 **16×16 逻辑像素**绘制（内容 12px），因此：

| 控件高度 | 图标外观 | 说明 |
| --- | --- | --- |
| 18px（顶栏/工具栏/底栏按钮） | 内容 12px，四周 3px 余量 | 推荐，最舒展 |
| 16px（行控件/浮动工具条/预设删除/下拉） | 内容 12px，四周 2px 余量 | 可用 |
| < 16px 的行 | **不允许直接放 16×16 图标** | 会把图标压到相邻文字行；需先把行高提到 16px，例如 `ColorPicker` 的「展开色板」行就从 10px 改成 16px（`TOGGLE_ROW_HEIGHT`） |

> 另外：`ColorPicker` 原来在展开行右侧又画了一遍当前颜色 hex（与输入框重复），已删除，只留箭头图标 + tooltip。

### 3.3 代码入口

```java
CRTEditorIcons.drawIn(c, CRTEditorIcons.Icon.COPY, x, y, w, h, CRTEditorIcons.State.ACTIVE);
CRTEditorIcons.state(enabled, highlighted, danger); // 推导 NORMAL/ACTIVE/DISABLED/DANGER
```

已改图片图标的控件：

| 区域 | 控件 | 原实现 |
| --- | --- | --- |
| 顶栏 | 撤销 / 重做 / 关闭 | 文字按钮 |
| 面板头 | 左右侧栏折叠（`‹ ›`） | 单字符按钮 |
| 中栏工具条 | 全选 / 复制 / 剪切 / 粘贴 | 文字按钮 |
| 底栏 | 复制整牌 / 粘贴整牌 / 清空整牌 / 撤销整牌 / 添加行 | 文字按钮 |
| 底栏右侧 | 缩放 `+` / `−` | 字符按钮 |
| 浮动元素工具条 | 左移 / 右移 / 复制 / 删除 | `← → 复 ✕` 字形 |
| 画布行控件 | 上移 / 下移 / 行背景色 / 删除 / 拖动排序手柄 | `↑ ↓ 色 ✕ ≡` 字形 |
| 预设卡片 | 删除 | `✕` 字形 |
| 右栏 | 返回 / 删除线路 / 下拉箭头 / 透明色 / 调色板展开 | `‹ ✕ ▾ 透明 色板` 字形或文字 |
| 右栏属性 | 八向箭头分段 | `← ↖ ↑ ↗ → ↘ ↓ ↙` 字形（`Segmented.setIcons`） |

## 4. 多语言兼容规则（重点）

1. **UI chrome 里禁止硬编码汉字字形**：图标一律走图集；颜色名、色板开关、行操作等文字全部移除或走 lang 键。
2. **名称/说明放 tooltip**：卡片名称、图标名称、行列操作全部 tooltip 化，tooltip 单行并按屏幕宽度裁剪。
3. **按钮尺寸与语言解耦**：操作按钮全部改成固定尺寸图标按钮，德语/俄语等长文案不会挤压工具条。
4. **文本一律带宽度约束**：标题 `scaledTextClipped`、状态文字先算可用宽度再决定是否绘制，
   顶栏状态文字与标题之间强制留 10px 安全距，宁可不画也不叠字。
5. 新增文案键（9 语言各一份）：`row.move_up/row.move_down/row.background/row.delete`、
   `zoom.in/zoom.out`、`color.toggle/color.none`、`drag.handle`。

> 说明：牌面内容本身（线路名「号线 / Line」、出入口「出口 / Exit」等）是 CRT 导视牌的设计内容，
> 由渲染层固定输出中英双语，不属于本次 UI 文案范围，未改动。

## 5. 牌面几何锁定：行高 / 牌宽不可手改，字号与图标随行高等比缩放

编辑器右栏「基本设置」原来提供 **行高（px）**、**宽度模式（固定/动态）**、**牌宽（格）**、
**固定宽度（px）**、**锁定宽高比** 五组可编辑控件。现在全部移除，改为只读信息 + 自动推导：

| 量 | 值 | 原因 |
| --- | --- | --- |
| 牌宽 | `格数 × 256px` | 方块牌面 1 格 = 0.5 方块 = 256 设计像素，方块决定了一行牌的总宽 |
| 行高 | `256px ÷ 行数` | 方块牌面高固定 0.5 方块 = 256px；整牌高度按行数均分 |
| 宽度模式 | 固定 | 方块宽度固定，动态宽度在 MC 里无法对应实体牌面 |

实现（`CRTSignLayout`）：

```java
CRTSignLayout.canonicalWidth(cellCount);      // max(32, cellCount * 256)
CRTSignLayout.canonicalRowHeight(rowCount);   // max(32, 256 / rowCount)
layout.signCells();                           // round(width / 256)
layout.normalizeGeometry(cellCount);          // 归一 width/rowHeight/widthMode/aspectLocked，返回是否改动
```

- **打开编辑器时归一**：`ClientPacketHelper.openCRTSignEditor/openCRTSignWallEditor` 用方块实际格数调用
  `normalizeGeometry`；旧存档里手改过的行高/牌宽会被修正，并在确实改动时回写一次（否则世界渲染会因
  设计长宽比与牌面不一致而出现上下/左右留白）。
- **行数变化时重算**：加行（`addRowAction`）、删行（`deleteRowAction`）、清空整牌（`clearSignAction`）
  都会把 `rowHeight` 重新设为 `256 ÷ 行数`；粘贴整牌（`pasteBoardAction`）与导入项目 JSON
  （`applyPendingJsonImport`）也会按当前方块牌面归一。
- **比例恒定**：渲染层（`CRTSignLayoutPainter`）的所有元素度量都以 `rowHeight` 为基准
  （`contentSize = rowHeight - padding × rowHeight`，字号/图标/内边距全部是它的比例），
  所以「加行 → 行高减半 → 文字与图标同步缩小」，牌面比例不会变。
- **行数上限 8**：行高下限 32px、整牌高度 256px，故最多 8 行；超过时提示
  `gui.nanbin.crt_editor.row.max`，避免派生行高被夹取导致比例失真。
- `CRTJsLayoutBake` 的格数兜底改为 `layout.signCells()`（原来用 `width / rowHeight`，在行高被均分后会算错）。

## 6. 回归检查清单

- [ ] 编译：`.\gradlew.bat :fabric:compileJava --offline` 通过（另跑 `:forge:compileJava` 同理）。
- [ ] 界面：所有面板/按钮/卡片/输入框/选区框/浮动工具条均为直角，无残留圆角。
- [ ] 左栏：无分类标题、无名称文字；hover 卡片有 tooltip，名称随语言变化。
- [ ] 图标：顶栏/工具条/底栏/行控件/预设删除均为图片图标；切深色模式后图标自动换深色一套。
- [ ] 多语言：切 de_de / ru_ru 后工具条不变形、状态文字与标题不重叠、tooltip 不溢出屏幕。
- [ ] 几何：右栏「基本设置」不再有行高/宽度的输入控件，只显示「牌宽/行高（自动）/行数」；
      加行后行高自动减半、文字与图标整体变小；删行后恢复；最多 8 行。
- [ ] 旧存档：打开一个手改过行高的旧牌，画布与世界渲染都不再出现留白（打开时几何被回写修正）。
- [ ] 功能回归：撤销/重做、复制/剪切/粘贴（元素与整牌）、添加行、行排序、缩放、
      图标选择、行背景色、预设保存/插入/删除。
