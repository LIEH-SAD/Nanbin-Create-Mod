# libs/

构建需要的第三方 jar 放在这里，**jar 本身不提交到 git**（体积大 + 第三方代码），只提交这份说明。
新克隆的仓库直接构建即可：构建会先跑 `fetchMtrLibs` 任务，把下面的 jar 自动下载到本目录。

## 文件来源

| 文件 | 来源 |
| --- | --- |
| `MTR-fabric-<mtrVersion>+<mc>.jar`<br>`MTR-forge-<mtrVersion>+<mc>.jar` | [Modrinth · Minecraft Transit Railway](https://modrinth.com/mod/minecraft-transit-railway) 的对应 release 资产（当前 `mtrVersion=4.0.5`，例如 `MTR-forge-4.0.5+1.20.1.jar`） |
| `Minecraft-Mod-API-Tools-0.0.1.jar`（可选） | [MTR 官方仓库的 libs/](https://github.com/Minecraft-Transit-Railway/Minecraft-Transit-Railway/tree/master/libs)。构建脚本以前用它查 Modrinth 上的版本号；现在 `buildSrc` 直接调 Modrinth v2 API，已经不再需要这个 jar |

MTR 的 jar 由 `gradle/node.gradle` 里的 `flatDir { dirs rootProject.file("libs") }` 解析，
所以文件名必须与上面完全一致（`MTR-<loader>-<版本>+<MC版本>.jar`）。

## 自动获取

~~~bash
./gradlew fetchMtrLibs
~~~

该任务按 `gradle.properties` 里的 `mtrVersion` / `stonecutterVersions`，把每个 MC 版本的
fabric / forge 两个 MTR jar 从 Modrinth 下载到本目录，已存在的会跳过。

CI（`.github/workflows/build.yml`）在构建前会自动执行这一步，所以：
- CI 不需要再手工准备 `libs/`；
- 新克隆的仓库 `./gradlew build` 也能直接跑起来。

## 手动放置

如果 Modrinth 暂时不可用（或想用别的构建版本），把 jar 按上表命名手动放进本目录即可，
`fetchMtrLibs` 检测到文件已存在就会跳过。