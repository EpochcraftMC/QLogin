# QLogin 1.1.0 构建与验证

## 2026 年 12 月 31 日的验证结果

[GitHub Actions 运行 52940646667](https://github.com/EpochcraftMC/QLogin/actions/runs/52940646667) 对应 [代码提交 829697b](https://github.com/EpochcraftMC/QLogin/commit/829697bbbca83c6738f3137ff0cd28804ac2fa4c)。按任务名称去重，共 192 项成功，包括矩阵规划、190 个模组任务和 1 个插件任务。之后的文档提交仅更新说明和清单。

第一次尝试有 190 项通过。Fabric 1.16.5 和 Forge 26.3 下载同一份 Gson 2.8.9 时分别收到 HTTP 404 和 429。复核了依赖文件的 SHA-256 后，在相同代码提交上重跑失败项，[Fabric 1.16.5](https://github.com/EpochcraftMC/QLogin/actions/runs/52940646667/job/163909621536) 和 [Forge 26.3](https://github.com/EpochcraftMC/QLogin/actions/runs/52940646667/job/163909622027) 均通过。[支持矩阵](support-matrix.csv) 的 `ci_job` 指向每个目标成功执行的任务。

| 范围 | 验证内容 | 数量 |
| --- | --- | ---: |
| 模组 | 对应服务端与加载器编译、JAR 完整性、注册登录、命令限制、重连、管理权限、两种 SQLite 旧表迁移 | 190 |
| Fabric / Quilt | 在 CI 中用真实加载器加载服务端类，检查连接 Mixin、适用版本的命令树 Mixin 和 SQLite 驱动 | 108 |
| Forge 1.17.1 起 / NeoForge | 在本地用相应安装器准备服务端，在进入游戏主逻辑前检查连接、命令树 Mixin 和 SQLite 驱动 | 58 |
| Forge 1.16.5 及更早版本 | 本地 JDK 8 验证适配器类、玩家接口、事件方法注解与签名，测试内存 SQLite 连接 | 24 |
| Paper | [插件构建、命令白名单、密码兼容性及 Bukkit 引用检查](https://github.com/EpochcraftMC/QLogin/actions/runs/52940646667/job/163905729272)，每个 API 检查 48 个成员 | 53 个 API，1 个 JAR |

预启动阶段使用独立的测试探针并在进入世界前退出。旧 Forge 的类加载检查使用对应版本的映射服务端和 Forge 类路径。验证没有覆盖真实玩家进服、客户端握手、代理服转发、其他模组和插件组合。Paper 具体检查项见 [API 表](paper-api.csv)，其中 1.16 单列为未检查。

还在 Java 8、16、17、21、25 分别使用 Forge 1.12.2、Forge 1.17.1、NeoForge 1.20.1、Quilt 1.21.1 和 Fabric 26.4.1 的正式 JAR 运行了认证回归。Paper 正式 JAR 也在 Java 8 下通过命令、密码和 SQLite 连接测试。Java 25 加载 SQLite 原生库时可能提示原生访问警告。

## 旧分支与故障对照

旧矩阵中的 77 个模组目标和 1 个插件目标全部保留，可查 `legacy_branch` 列。原分支保留原来的提交及 Actions 历史，新结果来自统一分支上的对应目标。

更新前记录的 264 次运行里有 200 次失败，涉及 74 个分支。[逐次对照表](build-history.csv) 列出了旧提交、日志可用性、已知故障和新的成功任务。32 份完整日志可以读取，157 份返回 HTTP 410，11 份返回 HTTP 404。后两组核对了残留的任务和检查注释，无法恢复的原因标为未知。运行 31352459190 没有可读任务，依据旧提交的工作流和产物路径对应到 Fabric 1.21.1。

| 可读日志中的问题 | 处理方式 |
| --- | --- |
| RetroFuturaGradle 的字节码版本 69、ForgeGradle 4.1 解析失败、缺少 Java 8 或 16 工具链 | 构建机统一到 JDK 25，用 `javac --release` 生成目标字节码，按版本锁定实际服务端、加载器和映射 |
| 1.18 至 1.19.2 的事件、命令上下文和消息接口变化 | 通过版本适配器和从服务端提取的 JVM 方法描述符生成绑定 |
| Loom 无法解析 `3-mojang`、缺少指定的 26.3 Fabric API | 直接按服务端和加载器依赖构建，移除对该解析路径及 Fabric API 的依赖 |

后续额外加载测试还发现 Forge 1.20.6 自带的 Mixin 0.8.5 无法识别 `JAVA_21`。构建现在根据 [FML 依赖表](../tools/fml-mixins.json) 读取每个版本实际支持的 Mixin 枚举，同时设置 QLogin 字节码和 Mixin 元数据。Forge 1.20.6 仍使用 Java 21 运行游戏，QLogin 目标为 Java 17。Forge 26.x 对应 Java 25 和 Java 21。

## 重建与打包

从仓库根目录执行，准备 JDK 25、Python 3.10 以上、curl 和 Maven。首次运行会下载锁定的依赖，缓存默认在 `.cache/`，也可以设置 `QLOGIN_CACHE` 指定本地目录。服务端和映射仅用于构建与测试，不随正式 JAR 分发。

以下 PowerShell 命令依次验证完整矩阵。需要预留服务端、依赖和产物的磁盘空间。单版本示例见 [README](../README.md)。

```powershell
$ErrorActionPreference = 'Stop'
$targets = (python tools/matrix.py | ConvertFrom-Json).include
if ($LASTEXITCODE -ne 0 -or !$targets) { throw '无法读取构建矩阵' }
$release = (Get-Content -Raw VERSION).Trim()
foreach ($target in $targets) {
    $mc = $target.mc
    $loader = $target.loader
    python tools/build.py $mc $loader
    if ($LASTEXITCODE -ne 0) { throw "$loader $mc 构建失败" }
    python tools/test.py "dist/QLogin-$release-$loader-$mc.jar"
    if ($LASTEXITCODE -ne 0) { throw "$loader $mc 认证测试失败" }
    if ($loader -in 'fabric','quilt') {
        python tools/loader_test.py $mc $loader
        if ($LASTEXITCODE -ne 0) { throw "$loader $mc 加载测试失败" }
    }
}
mvn -B -f paper/pom.xml clean package
if ($LASTEXITCODE -ne 0) { throw 'Paper 构建失败' }
python paper/check.py
if ($LASTEXITCODE -ne 0) { throw 'Paper API 检查失败' }
python tools/bundle.py "QLogin-$release-all.zip"
if ($LASTEXITCODE -ne 0) { throw '归档失败' }
```

只打包一个游戏版本可使用 `python tools/bundle.py QLogin-1.1.0-MC-26.4.1.zip --minecraft 26.4.1`。先准备该版本的所有模组和 Paper JAR。归档工具按文件名选取正式产物，校验 ZIP 和每个成员，拒绝覆盖已有归档。用 `--paper` 可指定从同一提交的 Actions 下载的正式插件。

## 核对文件

- 交付的模组 JAR 在本地构建，190 项均逐文件比对了 CI 输出的 `CONTENTS`。Paper 来自该次 CI 上传的正式产物。
- 矩阵的 `contents_sha256` 按 JAR 内成员名排序。依次写入 UTF-8 文件名、一个零字节及该成员解压内容的 SHA-256 二进制摘要，再对整体计算 SHA-256。这样可以忽略不同系统 ZIP 压缩方式造成的差异。
- 归档内的 `SHA256SUMS.txt` 与 `Modrinth-upload.csv` 使用实际交付 JAR 的整文件 SHA-256。上传前使用这份校验值。
