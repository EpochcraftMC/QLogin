# 核对 QLogin 1.2.2 候选包

[使用教程](README.md) · [升级与回退](upgrade-1.2.2.md) · [英文验收记录](../acceptance.md) · [1.2.1 历史记录](https://github.com/EpochcraftMC/QLogin/blob/1.2.1/docs/zh-CN/verification.md)

## 先确认文件来自哪次构建

本分支的版本支持表对应 [1.2.2 构建](https://github.com/EpochcraftMC/QLogin/actions/runs/53306199048)，源码提交为 [`7614ee9`](https://github.com/EpochcraftMC/QLogin/commit/7614ee91a9d8425829368f875feda48d8a147dd1)。179 个模组和 1 个共用插件已编译，未执行测试。

在[开发分支的 Actions](https://github.com/EpochcraftMC/QLogin/actions?query=branch%3Aupdate%2Fqlogin-1.2.2) 里打开成功的完整构建，仅构建时下载 `QLogin-packages`，包含测试的构建才会生成 `QLogin-tested-packages`。`BUILD-INFO.json` 记录了提交、运行链接、包数量和验收范围。完整构建的 `coverage` 为 `all`，含 `QLogin-1.2.2-all.7z`，内有 180 个安装包。`sample` 只含抽查版本。`QLogin-core` 是开发库。

解压到空目录。先看压缩包内的表格，核对 JAR 的 SHA-256。不同构建即使文件名相同，内容也可能不同。按游戏版本和加载器选择**一个**安装包，模组放入 `mods/`，Paper 或 Leaf 插件放入 `plugins/`。

如果 `BUILD-INFO.json` 中的 `build_only` 为 `true`，此次只编译打包，版本支持表和校验值可用，四张测试表只有表头。下表的测试数量仅适用于开启测试的完整构建。

| 记录 | 含测试的完整构建 | 能确认的内容 |
| --- | ---: | --- |
| [版本支持表](../support-matrix.csv) | 180 个文件 | 54 个 Fabric、54 个 Quilt、46 个 Forge、25 个 NeoForge，另加一个共用插件。查看版本、映射、依赖和文件校验值。 |
| [运行检查](../runtime-checks.csv) | 184 行 | 每个模组用目标 Java 运行。插件分别在 Java 8、16、17、21、25 上检查。 |
| [升级与回退](../upgrade-checks.csv) | 180 对文件 | 原版 1.2.1 和当前包逐一配对，用 Java 25 启动独立进程，检查升级前、升级后和还原后的数据。 |
| [插件 API 检查](../paper-api.csv) | 53 份 | 逐项核对插件使用的 Spigot API 成员。1.16 缺少独立的 API 记录。 |
| [实服记录](../server-checks.csv) | 随构建而定 | 每行对应一次实际开服和脚本玩家操作，给出服务端构建、客户端版本、连接方式、载具与重置结果。 |

Fabric 和 Quilt 另有真实加载器预启动与 Mixin 检查。Forge 和 NeoForge 用指定游戏与加载器依赖编译。26.4 和 26.4.1 还会使用游戏类检查模组的命令树。只有[实服记录](../server-checks.csv)里列出的具体组合完成了玩家进服操作。`world_result` 为 `not tested` 表示该包在这次构建中没有实服记录。插件使用同一个文件，需要同时核对宿主和游戏版本。

## 校验下载

`ARCHIVE-SHA256.txt` 记录 7z 文件的校验值，解压后的 `SHA256SUMS.txt` 按相对路径记录安装包的校验值。在 Windows PowerShell 中可按下例检查单个文件，按需替换路径。

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath '.\Fabric\QLogin-1.2.2-fabric-1.21.11.jar'
```

在 Linux 上可进入解压目录，执行 `sha256sum -c SHA256SUMS.txt`。若校验不一致，请暂停安装。打包流程会把共用的原生库分开传输，重新合成后再按每个原始 JAR 的 SHA-256 比对。实服记录还会核对提交、运行编号、版本、宿主和实际载入的文件。

## 如何判断验收范围

- 临时服务端只绑定回环地址。脚本用一次性离线 Java 账号，依次检查未注册、注册后、退出登录、乘矿车断线重连、管理员等待二步验证和完成二步验证。每个阶段都会检查常用命令、矿车、船和马。
- `mount_observation` 标明判定载具状态的方法。旧版模组可能只采样客户端乘客状态，新版可查询服务端。插件测试还核对位置、背包和乘客列表。`ordinary_list` 为 `HOST_DENIED` 表示普通玩家登录后仍需原版的 `/list` 权限。`world_breaks` 为 0 表示只有事件派发检查，空白表示没有执行该插件检查。
- `route` 含 Velocity 的记录用协议转换，关闭了身份转发。请同时查看 `client` 和 `minecraft` 两列。直连与转换后的结果不能混用。
- `completions` 记录客户端补全检查。普通玩家和管理员各检查一次 `/account`，管理员另检查一次 `/qlogin`。独立的邮箱回归使用回环 SMTP 服务，覆盖加密邮件投递和证书名称不符等失败场景，没有连接真实邮箱。
- 私密改密检查涵盖独立终端隐藏输入、受检日志中没有新密码、原连接断开。两列宿主日志观察值分别记录普通测试命令参数和拒绝命令的无敏感标记。Paper 与 Leaf 关闭了 `commands.log`。请自行核实正式服的代理、审计插件和客户端历史设置。
- 正版在线认证、原生基岩版客户端及真实 Floodgate 身份转发仍需在对应环境确认。自动化身份模拟只能核对接口和状态变化。启用[短时重连](integrations.md#短时重连)前请先核实网络入口，默认保持关闭。

上线前按[升级指南](upgrade-1.2.2.md)做一次停服备份和还原演练，确认数据库、密钥、配置和语言文件出自同一备份。反馈兼容问题时请附版本、加载器、Java、客户端路径、JAR 校验值和具体步骤。隐藏账号、地址、密钥和验证码，安全问题使用[私密报告](../../SECURITY.md)。
