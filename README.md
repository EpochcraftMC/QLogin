# QLogin

QLogin 是 Minecraft 服务端登录认证项目，按 Minecraft 版本和加载器保留独立分支。每个分支独立构建，旧版本的 Gradle 与 Java 要求不同。

## 当前仓库结构

- `main`：项目入口、版本目录和手动构建工作流。
- `v1.*-fabric`：Fabric 版本分支。
- `v1.*-forge`：Forge 版本分支。
- `v1.*-neoforge`：NeoForge 版本分支。
- `paper-plugin`：Paper/Bukkit 插件分支，基于 1.12.2 API 编译。

版本分支存在表示仓库有对应源码，不代表已经在所有平台构建或实机验证。请查看 [`docs/support-matrix.csv`](docs/support-matrix.csv) 和 GitHub Actions 的构建结果。当前没有 Quilt 专用分支。

## 最新版本进展

| Minecraft | 加载器 | 分支 | 状态 |
| --- | --- | --- | --- |
| 26.4.1 | Fabric | `v1.26.4.1-fabric` | 已添加并推送；GitHub Actions 确认 Fabric Loom 无法解析 Mojang `3.4.3-mojang` LWJGL 版本 |
| 26.4 | Fabric | `v1.26.4-fabric` | 已添加并推送；GitHub Actions 确认同一 Fabric Loom 版本解析错误 |
| 26.3 | Fabric | `v1.26.3-fabric` | GitHub Actions 构建通过 |
| 26.2 | Fabric / NeoForge | `v1.26.2-*` | 上游已有分支；Fabric 本地构建遇到 NeoForge Maven 连接超时 |
| 1.12.2 | Forge / Paper API | `v1.12.2-forge`, `paper-plugin` | 上游已有分支；尚未在本次整理中逐一构建 |

## 构建版本分支

在 GitHub Actions 运行 `Build selected version`，填写分支名，并按该分支的 Gradle 配置选择 Java 8、17、21 或 25。旧版本应使用各自的 Java/Gradle 组合。构建只针对一个版本分支执行。

本地 Gradle 示例：

```powershell
./gradlew :v1_21_1-fabric:build --no-daemon
```

Paper 插件示例：

```powershell
cd paper-plugin
mvn clean package
```

## 支持矩阵

完整分支列表见 [`docs/support-matrix.csv`](docs/support-matrix.csv)。历史分支尚未全部通过当前 CI，矩阵不会把“有源码”描述成“已验证可用”。

## 贡献新版本

1. 以最近的可用版本分支为基础建立新分支。
2. 更新 Minecraft、加载器、API 和元数据依赖版本。
3. 在对应 Java 环境运行构建，并上传构建产物。
4. 将结果记录到支持矩阵，构建失败时附上可复现错误。

---

QLogin is a server-side authentication project. Versions are maintained on separate branches because Minecraft releases and mod loaders require different Gradle and Java toolchains. A branch in the support matrix means source exists. It does not imply a successful build or runtime test.
