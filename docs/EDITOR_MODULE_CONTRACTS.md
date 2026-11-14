# CRT 导视牌编辑器：模块契约（供并行开发）

目标：把网页项目 CRT-Sign-Web-Editor 的导视牌编辑器 → Minecraft 屏幕（浅色现代 UI）。
功能规格见 [WEB_EDITOR_SPEC.md](WEB_EDITOR_SPEC.md)；MTR 数据联动见 [MTR_DATA_BINDING.md](MTR_DATA_BINDING.md)（若尚未生成，以实现时的代码为准）。

## 已就绪的数据层（Lead 已提交，勿改）

包 `com.Nanbin.signage.crt`（公共端，服务端可用）：

- `CRTSignLayout`：整牌布局（widthMode/width/rowHeight/aspectLocked/backgroundColor/frameWidth/frameColor/rows），
  `toJson()` / `fromJson(String)`、`createBlank(cellCount)`、行/元素增删移动、`findElement`、`findElement` 等等。
  **牌宽/行高是派生量**：`canonicalWidth(cells)` = 格数 × 256、`canonicalRowHeight(rows)` = 256 ÷ 行数，
  `signCells()` 取当前格数，`normalizeGeometry(cellCount)` 归一这四个字段（编辑器内不允许手改，详见
  [EDITOR_UI_RESTYLE.md](EDITOR_UI_RESTYLE.md) §5）。
- `CRTSignLayout.Row`：`id`、`backgroundColor`（可空）、`elements`。
- `CRTSignElement`：`id/type/color/backgroundColor/elementAlign/padding*/paddingAuto/textZh/textEn/text/bold/align/
  arrowDirection/thicknessRatio/lines/textColor/nameSink/blockColor/code/widthRatio/icon/rotation`，
  以及 MTR 绑定 `binding`（`CRTSignElement.DataBinding`）与 `bindingIds`。
  `applyDefaults(type)`、`copy()`、`toJson()`、`fromJson(JsonElement)`。
- `CRTSignElementType`：10 种元素，`id` 与网页一致。
- `CRTSignClipboardData`：元素剪贴板（JSON 与网页项目兼容）。
- `CRTSignHistory`：撤销/重做（JSON 快照）。
- `CRTSignDataContext`：MTR 数据访问接口（线路名/英文名/编号、车站名合并、出口字母、站台名、上一站/下一站）。
- 「图标 + 文字」标志的拆分：`client/CRTRailwaySignEditor/legacy/CRTSignWithText`
  （`customText` 非空的 signId → `ICON` 元素 + `BILINGUAL_TEXT` 元素；`small` 图标 0.75 行高、
  `flipCustomText` 文字在左、文字颜色按底色明暗取黑/白；数据绑定类 id 不拆分）。
  编辑器调色板（`CRTSignEditorScreen#createPaletteElements`）与旧数据导入（`CRTSignLegacyImporter`）共用它，
  保证「signs.json 加载的带文字标识」在任何入口都不会丢字。

视觉常量：`com.Nanbin.client.Screen.CRTEditorTheme`（网页 style.css 的 :root 颜色/尺寸/字号，浅色主题）。
**不要改成暗色主题**。

文本字号比例**按重庆标准 1-1-1 表一**（英文 cap 高 = 中文字高/2、中英间距 = 中文字高/4）由
`CRTSignLayoutPainter` 按实际加载字体的墨区比动态推导；对照与实测见
[TEXT_STYLE_STANDARD_CHECK.md](TEXT_STYLE_STANDARD_CHECK.md)。

**字体（全项目统一）**：`assets/nanbin/font/` 只保留 4 个字体文件 ——
中文常规 `sourcehansanshwsc_regular.otf`（思源黑体 HW SC Regular）、中文粗体 `sourcehansanssc_bold.otf`、
英文/数字常规 `sourcesans3_regular.ttf`、英文/数字加粗 `sourcesans3_semibold.ttf`。
`CustomFontTextureCache.FontType`：`SOURCE_HAN_REGULAR` / `SOURCE_HAN_BOLD` / `SOURCE_SANS_REGULAR` / `SOURCE_SANS_SEMIBOLD`；
文本渲染统一走 `FontType.forText(text, bold)`（含 CJK → 思源黑体，纯英文/数字 → Source Sans 3），
`FontType.resolve(requested, text)` 保留调用方字重。旧的阿里巴巴普惠体与 Source Sans 3 Bold 已删除。网页常数 `EN_FONT_RATIO/ZH_EN_GAP`
仅保留为字体不可用时的回退，不要再拿它直接乘字号。

### 元素类型扩展（网页编辑器没有、本 mod 新增）

除网页原有十种元素外，本 mod 增加了：

| 类型 | id | 说明 |
| --- | --- | --- |
| 出口信息条 | `exit-info` | 箭头 + 出口编号 + 「出口 / Exit」标签 + MTR 出口目的地（中英各一行） |
| 线路信息条 | `route-info` | 多条线路并排（色条 + 编号）+ 「号线 / Line」标签 |
| **双层文字** | **`bilingual-grid`** | **多组「中文行 + 英文行」，按 1/2 层排布、列对齐**：出口牌上的街道名称列表（参考标准 1-1-6 的街道名称组：中文 115pt / 英文 76pt、组间距 1.5a）。字段：`bilingualItems`（`{zh,en}` 列表，JSON `items`）、`gridRows`（1/2，JSON `gridRows`）、`bold`、`textScale`（字号比例 0.4~2.0，JSON `textScale`）。字号 = 层高 × **62%** ÷ 实际文字的墨区块高（不铺满整层，上下留白；双层时两层各占约 27% 牌高，与参考图一致），中英比例仍按表一；再乘 `textScale` 供用户微调。元素宽度 = 各列最大文字宽 + 组间距（`GRID_COLUMN_GAP_RATIO = 0.12 × 内容尺寸`）。编辑器属性面板：层数、粗体、字号比例滑条、每组「中文/英文」两个输入框 + 增删组；调色板新增对应卡片（纯缩略图）。 |

组合还原参考图：`ARROW`（←）+ `BIG_NUMBER`（5C）+ **双层文字**（街道名称）+ `BIG_NUMBER`（5A/B）+ `ARROW`（→），
底色用行背景 / 牌背景黄色即可。

**大字 / 数字类元素的粗体开关**：`big-number`、`number-line`（编号数字）、`entrance` / `exit`（编号）、
`exit-info`（出口编号）、`route-info`（线路编号）、`text-line`（大字线路名）都支持 `props.bold`：
- 默认：上述编号/大字默认 **粗体**（数字 = Source Sans 3 Bold，CJK = Source Han Sans Bold），与旧版观感一致；
  `text-line` 大字默认常规（旧版如此）；
- 取消粗体：数字回退到 Alibaba PuHuiTi Regular 的数字，CJK 回退到中文字体常规；
- 旧 JSON 没有 `bold` 字段时按各类型默认值处理，不会改变已保存牌面的观感；双语文字/双层文字沿用各自默认（常规）。

![大字粗体开关](bold_toggle_mock.png)

![双层文字（2 层 × 8 组）示意](bilingual_grid_mock.png)

方块实体已加 `getSignLayout()/setSignLayout(String)`（铁路牌 `BlockCRTRailwaySign.BlockEntityCRTRailwaySign`、
墙挂牌 `BlockCRTRailwaySignWall1.BlockEntity`），保存包：`PacketUpdateCRTSignLayout(BlockPos, String json)`。

## 模块 A：布局渲染（layout-render）

包 `com.Nanbin.client.Drawing`，新文件（可小幅修改 `JSDrawSink` / `JSSignTextureBaker` / `CustomFontTextureCache`，只加不改既有行为）：

1. `CRTSignTextMetrics`：用 java.awt.Font（`CustomFontTextureCache` 已加载的字体，必要时加 public 取字体方法）提供
   `advance(text, fontType, weightBold, sizePx)`、`ascent(...)`、`descent(...)`、`ink(...)`（对齐网页 core.js 的 Canvas 测量语义，
   不可得时用 0.75/0.2 倍字号回退）。
2. `CRTSignLayoutFrame`：一帧布局结果（设计像素坐标，原点左上）：
   - `public final float width, height;`、`List<RowFrame> rows;`
   - `RowFrame { CRTSignLayout.Row row; int rowIndex; float y, height, contentWidth; List<ElementFrame> elements; }`
   - `ElementFrame { CRTSignElement element; String rowId; int rowIndex, index; float x, y, width, height; }`
   - `ElementFrame findElement(String elementId)`、`ElementFrame hitTest(float px, float py)`、`int rowAt(float py)`。
3. `CRTSignLayoutPainter`：
   - `static CRTSignLayoutFrame layout(CRTSignLayout layout, CRTSignDataContext data)`
     （按 WEB_EDITOR_SPEC §5.1–5.7 的盒模型/三通道/各元素 metrics 公式，绑定数据替换字面文本）
   - `static void draw(JSDrawSink sink, CRTSignLayoutFrame frame, CRTSignDataContext data)`
     （sign-bg → 每行 row-bg → 元素盒背景 → 元素内容 → 灰框；全部画到 JSDrawSink；
      文字用 `FittedTextRenderer`/`CustomFontTextureCache` 生成 NativeImage 后 `sink.drawImage`，图标用 signs.json 贴图 `sink.drawTexture`，
      多边形（箭头/徽标）用新增的 `sink.fillPolygon(float[] xs, float[] ys, int color)`）
   - `static void drawElementStandalone(JSDrawSink sink, CRTSignElement element, float rowHeight, CRTSignDataContext data)`（左栏卡片缩略图）
   - `static JSSignTextureBaker.Baked bake(CRTSignLayout layout, CRTSignDataContext data, String cacheKey)`（世界渲染用；内部内容指纹用 layout JSON + frame 数据）
4. `CRTSignLayoutPreview`（编辑界面顶部预览，GUI 绘制）：
   ```java
   public static final class Transform { float x, y, width, height, scale; CRTSignLayoutFrame frame;
       float toScreenX(float layoutX); float toScreenY(float layoutY);
       float toLayoutX(float screenX); float toLayoutY(float screenY); }
   public static Transform draw(GraphicsHolder graphics, float x, float y, float width, float height,
       CRTSignLayout layout, CRTSignDataContext data, String cacheKey,
       @Nullable String selectedElementId, int hoverRowIndex, boolean drawRowChrome);
   ```
   预览 = 与世界渲染同一套 `bake` 结果贴图 + 选中框/行带等叠加层；返回 Transform 供屏幕做命中测试。
   同时提供 `static void drawBackground(GraphicsHolder g, float x, float y, float w, float h)` 画画布区底色。

要求：严格按 WEB_EDITOR_SPEC 的常量/公式；文字测量用 java.awt 字体实际墨区（不要等宽近似）；
箭头多边形按 §5.7.1 的点集；图标 id → 本 mod 贴图映射（`nanbin`/`crt_*` 标志与网页服务图标 id 的对照表自行建立，未知回退 `crt_railway`）。
编译验证：`.\gradlew.bat :fabric:1.20.1:compileJava --configure-on-demand --offline --console=plain`。

## 模块 B：编辑界面（editor-ui）

新文件（不碰 A 的文件、不碰已有 `CRTSignEditorScreen`/`CRTSignDoubleScreen`）：
- `com.Nanbin.client.Screen.CRTSignEditorScreen`
- `com.Nanbin.client.Screen.CRTEditorWidgets`（自绘控件：按钮/图标按钮/输入框/滑条/颜色选择/下拉/复选/滚动区/tooltip，浅色主题）
- `<lang>` 仅追加 `gui.nanbin.crt_editor.*` 键

构造契约（Lead 的 wiring 会这样调用）：

```java
public CRTSignEditorScreen(@Nullable ScreenExtension parent, BlockPos signPos,
        CRTSignLayout layout, CRTSignDataContext data,
        CRTSignEditorHost host)
```

`CRTSignEditorHost`（Lead 提供，位于 `com.Nanbin.client.Screen`）：

```java
public interface CRTSignEditorHost {
    void save(CRTSignLayout layout);                    // 每次改动后调用（可节流），关闭时也会调用
    List<DashboardListItem> getRoutesForList();         // MTR 线路（DashboardListItem）
    List<DashboardListItem> getStationsForList();
    List<DashboardListItem> getExitsForList();
    List<DashboardListItem> getPlatformsForList();
}
```

界面要求（对齐 WEB_EDITOR_SPEC §2/§3/§6，浅色、直角、纯图标）：
- 三栏：左 260 元素选择区（**纯图标卡片网格**：方向图标 12、服务图标、双语文本、小号双语、大文本、数字线路、文本线路、出入口、出口、空白；名称只在 hover tooltip）；
  中：选择/剪贴板工具条（图片图标）+ 画布（`CRTSignLayoutPreview`）+ 行控件（添加行/行上移下移删除）+ 底部缩放信息；
  右 260：未选中→标识牌设置（**牌宽/行高/行数只读**，由方块牌面自动决定；背景色、灰框宽/色可改）；
  选中元素→元素属性（类型专属字段 + 颜色/背景/对齐/内边距/粗体/旋转…）；多选→批量属性。
- 交互：点击选中、Ctrl 多选、Shift 范围选择、拖拽元素换行/排序、←/→ 微调、Delete、Ctrl+A/C/X/V/Z/Y、Escape；
  行背景色；元素数据绑定按钮（线路/车站/出口/站台 → 打开 MTR `DashboardListSelectorScreen`）。
- MTR 联动：`data` 提供实时数据；属性面板"绑定"下拉可选 `CRTSignElement.DataBinding`，绑定后元素显示 MTR 实际内容。
- 所有改动走 `CRTSignHistory`（撤销重做）+ `CRTSignClipboardData`（复制粘贴），并调用 `host.save(layout)`。
- 控件全部自绘（`GuiDrawing` + 文字），不要用原版浅色 ButtonWidget；输入框可用自绘 + keyPressed/charTyped。
- 视觉：`CRTEditorTheme` 的颜色/圆角/间距；卡片 hover、选中蓝框、危险色删除按钮、空态提示。

要求：先交付可编译可运行的"能选中/能改属性/能增删元素/能保存"的最小闭环，再迭代拖拽与批量属性；每轮编译通过。
