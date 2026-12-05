# YMTR 1.20.1 3.6.6.1 升级与渲染适配记录

升级目标：`MTR-fabric-1.20.1-3.6.6.1.jar` / `MTR-forge-1.20.1-3.6.6.1.jar`
（Modrinth `U75MCH6y`，版本 id：Fabric `ZTc6RnIB`、Forge `pn8Hmy7R`）。

上一目标版本为 3.6.3。

## 1. libs 与构建

- `libs/` 中只保留 3.6.6.1 的补丁包：
  - `MTR-fabric-1.20.1-3.6.6.1-patched.jar`
  - `MTR-forge-1.20.1-3.6.6.1-patched.jar`
- 补丁由 `tools/MtrJarPatcher.java` 生成，内容与 3.6.3 时相同：只删除
  `mtr/screen/WidgetShorterSlider.class` 里与 intermediary/srg 名重映射后同名的死方法
  `renderButton(...)`。3.6.6.1 仍带这两个重名方法，不补丁会在 Loom 重映射阶段报
  `Mapping target name conflicts detected` 并中止构建。
- `common/build.gradle`、`fabric/build.gradle`、`forge/build.gradle` 的 `modImplementation`
  已指向新文件名。

重新生成补丁包：

```bat
javac -cp asm.jar -d out tools/MtrJarPatcher.java
java -cp "asm.jar;out" MtrJarPatcher MTR-fabric-1.20.1-3.6.6.1.jar libs/MTR-fabric-1.20.1-3.6.6.1-patched.jar
java -cp "asm.jar;out" MtrJarPatcher MTR-forge-1.20.1-3.6.6.1.jar  libs/MTR-forge-1.20.1-3.6.6.1-patched.jar
```

## 2. 与 3.6.3 的 API 差异（对本工程有影响的部分）

对两版 jar 做了逐类哈希对比（Fabric/Forge 均核对）。本工程实际调用的渲染/数据类
**字节码完全相同**：

`RenderRailwaySign`、`RenderRouteBase`、`StoredMatrixTransformations`、`IDrawing`、
`CustomResources`、`RailwaySignScreen`、`BlockRailwaySign`、`ModelMapper`、
`ModelDataWrapper`、`UtilitiesClient`、`RenderLayerMapper`、`BlockEntityMapper`、
`RegistryClient`。

有变化但不影响本工程的：

- `mtr.render.MoreRenderLayers`：缓存内部结构重写（`getLight` 改为 `String` 键、
  拆分 INTERIOR/EXTERIOR 缓存），公开方法与返回值不变（`getLight` 仍是
  `RenderLayer.getBeaconBeam`，`getExterior` 仍是 `getEntityCutout`）。
- `mtr.block.BlockPSDAPGDoorBase` / `TileEntityPSDAPGDoorBase`：新增
  `redstoneTick()`（3.6.6 的屏蔽门红石控制）。本工程的 CRT 门方块/BE 继承该基类，
  自动获得新行为；`getOpen()` 仍读取同一个 `open` 字段，门灯/门页渲染无需改动。
- `mtr.client.Config`：仅新增 `enableRecommendedSpeed` / `cullVehiclesOutsideView`。
- `mtr.MTR` / `MTRClient` / `Keys`：仅新增网页仪表板相关成员，`Keys.MOD_VERSION` 仍可用。

本工程未涉及列车/载具渲染，3.6.6 的“优化载具渲染”（`TrainRenderCulling`、
`RenderTrains$QueuedRenderLayer`、`DynamicTrainModel` 等）不需要适配。

## 3. 渲染适配：统一手写顶点的渲染层

3.6.3 现场反馈过“导视牌只显示一片白”。当时的修复（commit `d35746b`）只覆盖了
`RenderCRTRailwaySign`，根因写在该类的注释里：

- `IDrawing.drawTexture` 写出的是**实体顶点格式**（position/color/uv/overlay/light/normal）。
- `MoreRenderLayers.getLight(texture, ...)` 实际返回 `RenderLayer.getBeaconBeam(...)`：
  **方块顶点格式**、不写深度、关背面剔除。
- 两者混用，轻则底板/内容深度错乱，重则在部分显卡/驱动组合上整块画成死白；
  且该 API 的缓存键在 MTR 小版本间会变，属于跨版本不稳定接口。

本次把工程里**所有** `IDrawing.drawTexture` + `MoreRenderLayers.getLight` 的组合统一到
新增的 `com.Nanbin.client.Drawing.CrtRenderLayers`，并且用**自发光实体层**
`RenderLayer.getEntityTranslucentEmissive`：

| 渲染器 | 位置 | 改动 |
| --- | --- | --- |
| 铁路指示牌（立柱） | `RenderCRTRailwaySign.drawTexturedRect` / 背景 / 色条 | → `CrtRenderLayers.emissive` |
| 墙挂导视牌 | `RenderCRTRailwaySignWall1.drawTexturedRectZ` | → `CrtRenderLayers.emissive` |
| 旧版格子牌绘制 | `CRTLegacySignDrawing.drawWorldTexture` / `drawTextureZ` | → `CrtRenderLayers.emissive` |
| 屏蔽门吊板 | `RenderCRTPSDTop1` 站名/线路图贴图 | → `CrtRenderLayers.emissive` |
| 站台信息屏 | `RenderCRTStationInfo1` / `RenderCRTStationInfo1Double` 的贴图与图标 | → `CrtRenderLayers.emissive` |
| 站名牌 | `RenderCRTStationName1/2`、`RenderOrdinaryStationName` | 文字贴图 → `CrtRenderLayers.emissive`；牌面底板改由渲染器画（模型白面板已移除，无站名时 `#313131`） |
| 路名牌 | `RenderRoadNameBlock` | → `CrtRenderLayers.emissive` |

**为什么必须是自发光层**：普通实体层 `getEntityTranslucent` 跑
`rendertype_entity_translucent`，会按顶点法线做 `minecraft_mix_light` 方向光衰减。
`IDrawing.drawTexture` 的法线来自 `facing`，朝北/朝南的牌面被压到约 0.73：
白底 `#FFFFFF` → `#BABABA`、黄底 `#FCD600` → `#B89D00`，也就是现场反馈的「颜色发灰」。
自发光层不采样 lightmap、不做 mix_light，只做 `texture * vertexColor`，
牌面颜色与编辑器预览一致，且夜间自发光。

**无元素状态**：布局里一个元素都没有（或元素全部丢失、只烘出底色）时，
牌面渲染为整块纯 `#313131`；从未设置过内容的牌（无布局且格子全空）同样画 `#313131`，
不再使用原来的浅灰占位 + 描边。站名牌没有站名时也是整块 `#313131`。
判定用 `JSSignTextureBaker.Baked.isFlatColor(...)`。
站名牌原来的白色面板来自方块模型（`crt_station_name_block` 的 south 面，`nanbin:block/white`），
它受方块光照/方向光影响会变成 `#BABABA` 的灰；本次移除该模型面，底板改由渲染器以自发光层绘制。

门方块（`RenderCRTAPGDoor1/2`、`RenderCRTPSDDoor1`）里的 `Model.render` 保持使用
`MoreRenderLayers.getLight`：这是 MTR 自身渲染门模型的既定写法，且门灯需要自发光，
不在本次“手写顶点”范围内。

## 4. 验证

### 编译/打包

- `:common:compileJava`、`:fabric:compileJava`、`:forge:compileJava` 通过。
- `:fabric:remapJar`、`:forge:remapJar` 通过（说明 3.6.6.1 没有引入新的重映射冲突）。
- `gradlew build` 通过，产物：
  `build/release/Nanbin-3.1.0+1.20.1+fabric+mtr3.jar`、
  `build/release/Nanbin-3.1.0+1.20.1+forge+mtr3.jar`。
- Forge 侧仅做编译/`remapJar` 验证（未启动 Forge 客户端）；Fabric 侧做了真实客户端测试。
- `tools/MtrJarPatcher` 对新包各只删除 1 个方法。

### 运行时 A/B（Fabric 1.20.1，生产客户端）

- 3.6.3 与 3.6.6.1 各启动一次真实客户端，进入同一个测试存档
  （`recon/prodclient/saves/prodsign`），相同视角 F2 截图。
- 像素差异：`maxdiff=44`，全图只有 2 个像素差异 >8（右手/手持物动画区域），其余像素差异 ≤8；
  视觉上两版一致。
- 截图与 diff 证据：`recon/shot-363.png`、`recon/shot-3661.png`、`recon/diff363.py`。

### 墙挂牌 / 屏蔽门吊板 / 站台信息屏（本次改动路径）

这三个渲染器的改动只替换渲染层，几何、UV、颜色、光照参数均保持原值。用合成场景
（命令放置 `nanbin:crt_railway_sign_wall_1` 并写入 `crt_sign_layout`）在 3.6.6.1
客户端验证了方块模型、渲染器注册与运行期无异常；但 `/data merge` 写入的方块实体数据
不会同步到已加载区块的客户端（同一区块内传送不触发重载），因此该合成场景未呈现牌面内容，
不能作为“内容像素”基线。真正的内容渲染仍以现有导视牌场景的 A/B 为准（同一套
`IDrawing.drawTexture` 绘制代码）。

## 5. 下次升级清单

1. 从 Modrinth 下载新 fabric/forge jar。
2. 用 `tools/MtrJarPatcher` 生成 `libs/MTR-*-patched.jar`。
3. 改三个 `build.gradle` 的文件名。
4. 对比新旧 jar 中本工程 import 的 MTR 类（哈希 + `javap`），确认无签名/行为变化。
5. `gradlew :common:compileJava :fabric:compileJava :forge:compileJava` 与
   `:fabric:remapJar :forge:remapJar`。
6. 用 3.6.3 客户端做一次同视角 A/B 截图，像素对比。
