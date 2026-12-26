# YMTR 1.20.1 3.6.7.1 升级记录

升级目标：`MTR-fabric-1.20.1-3.6.7.1.jar` / `MTR-forge-1.20.1-3.6.7.1.jar`
（官方发布包，直接放入 `libs/`；截稿时 Modrinth `U75MCH6y` 上最新仍是 3.6.6.1）。
上一目标版本为 3.6.6.1（见 [`MTR_UPGRADE_3.6.6.1.md`](MTR_UPGRADE_3.6.6.1.md)）。

## 1. libs 与构建

- `libs/` 中新增补丁包（旧 3.6.6.1 补丁包保留，便于回退）：
  - `MTR-fabric-1.20.1-3.6.7.1-patched.jar`
  - `MTR-forge-1.20.1-3.6.7.1-patched.jar`
- 补丁仍由 `tools/MtrJarPatcher.java` 生成，规则与 3.6.6.1 相同：只删除
  `mtr/screen/WidgetShorterSlider.class` 里与 intermediary/srg 名重映射后同名的死方法
  `renderButton(...)`。3.6.7.1 仍带这两个重名方法，不补丁会在 Loom 重映射阶段报
  `Mapping target name conflicts detected` 并中止构建。
- 补丁前后条目名逐一比对一致（fabric 6947、forge 6636），每个包各删除 1 个方法。
- `common/build.gradle`、`fabric/build.gradle`、`forge/build.gradle` 的 `modImplementation`
  已指向 3.6.7.1；`fabric.mod.json` 依赖下限改为 `>=1.20.1-3.6.7.1`，
  `mods.toml` 的 mtr 版本范围改为 `[1.20.1-3.6.7.1,4.0.0)`。

重新生成补丁包：

```bat
javac -cp asm.jar -d out tools/MtrJarPatcher.java
java -cp "asm.jar;out" MtrJarPatcher MTR-fabric-1.20.1-3.6.7.1.jar libs/MTR-fabric-1.20.1-3.6.7.1-patched.jar
java -cp "asm.jar;out" MtrJarPatcher MTR-forge-1.20.1-3.6.7.1.jar  libs/MTR-forge-1.20.1-3.6.7.1-patched.jar
```

## 2. 与 3.6.6.1 的 API 差异

对两版 jar 逐类 CRC 对比（Fabric / Forge 均核对）：

- **无任何类字节变化**（`changed = 0`）。本工程用到的 `mtr.*` API（全部 63 个 import）
  与 3.6.6.1 字节级一致，无需适配。
- 仅新增功能类（Fabric / Forge 各 +60）：列车调度 `mtr.dispatch.*`、
  `mtr.client.TrainDispatchClient`、`mtr.data.TrainDispatchState`、
  `mtr.client.ShuntClient`、`mtr.render.RenderShuntOverlay`、
  `mtr.mixin.MouseHandlerMixin`，以及 `assets/mtr/webdashboard/` 下新的网页仪表板脚本。
- 唯一删除项是 architectury inject 内部 devjar 的 `PlatformMethods.class`
  （构建期临时产物，不是公开 API）。

结论：3.6.7.1 相对 3.6.6.1 是纯增量更新，本次升级不改任何业务代码。

## 3. 验证

- `gradlew build` 通过（BUILD SUCCESSFUL，约 2m24s），产物：
  `build/release/Nanbin-3.1.361205-hotfix+1.20.1+fabric+mtr3.jar`、
  `build/release/Nanbin-3.1.361205-hotfix+1.20.1+forge+mtr3.jar`。
- `:fabric:remapJar`、`:forge:remapJar` 通过，未出现新的重映射冲突。
- 构建日志中仍有既有的 `Cannot remap method_25426 / m_7856_ ... [mtr/screen/RailwaySignScreen]`
  警告：这是 `RailwaySignScreenMixin` 为三套映射名各写一份 `@Inject(require = 0)` 的预期行为，
  与本次升级无关。
- 因两版对应类字节完全一致，本次未重复做真实客户端 A/B 截图对比。
