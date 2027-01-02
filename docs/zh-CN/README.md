# QLogin 1.2.2 使用教程

[English](../README.md) · [上一正式版 1.2.1](https://github.com/EpochcraftMC/QLogin/releases/tag/1.2.1) · [版本支持表](../support-matrix.csv) · [提交问题](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml)

**第一次开服请看[中文快速上手](quick-start.md)**，其中包括插件和四种模组的下载示例、安装目录、文件校验和首次登录步骤。

从 [GitHub 正式版](https://github.com/EpochcraftMC/QLogin/releases/tag/1.2.2) 下载与你的服务端匹配的一个 JAR。[本次构建](https://github.com/EpochcraftMC/QLogin/actions/runs/53306199048)仅编译打包，未执行测试。版本支持表列出 180 个安装包及其 SHA-256。使用旧版时请阅读 [1.2.1 教程](https://github.com/EpochcraftMC/QLogin/tree/1.2.1/docs/zh-CN)。

QLogin 装在服务端，玩家用原版客户端即可登录。进服后，标题显示当前步骤，副标题给出命令，物品栏上方显示剩余时间。服主可以在语言文件中修改这些提示。

| 想完成的事 | 教程 |
| --- | --- |
| 从 1.2.1 升级、备份密钥和回退 | [1.2.2 升级指南](upgrade-1.2.2.md) |
| 查看实服、加载器和 API 检查范围 | [中文验收指南](verification.md) · [已知限制](../acceptance.md) |
| 选择 JAR、首次开服、升级旧版本 | [安装与升级](#安装与升级) |
| 注册、登录、改密码、绑定邮箱、开启二步验证 | [玩家操作](#玩家操作) |
| 修改界面和语言、管理账号 | [服主配置与管理](server.md) |
| 设置 SMTP、正版免登录和基岩版兼容 | [邮箱与跨平台登录](integrations.md) |
| 迁移 AuthMe 或其他登录插件数据 | [数据迁移](migration.md) |
| 接入事件和查询登录状态 | [开发者接入](developer.md) |
| 排查常见问题 | [故障排查](#故障排查) |

## 安装与升级

### 第一步，选对文件

从服务端启动日志确认 Minecraft 版本、加载器和 Java 版本。在[版本支持表](../support-matrix.csv)找到对应的文件，核对 SHA-256。每台服务器只安装一个 JAR。完整压缩包要先解压，再取出需要的文件。

| 服务端示例 | 文件名 | 放置位置 |
| --- | --- | --- |
| Fabric 1.21.1 | `QLogin-1.2.2-fabric-1.21.1.jar` | `mods/` |
| Quilt 1.21.1 | `QLogin-1.2.2-quilt-1.21.1.jar` | `mods/` |
| Forge 1.21.1 | `QLogin-1.2.2-forge-1.21.1.jar` | `mods/` |
| NeoForge 1.21.1 | `QLogin-1.2.2-neoforge-1.21.1.jar` | `mods/` |
| Paper 或 Spigot | `QLogin-Paper-1.12.2-26.4.1-1.2.2.jar` | `plugins/` |

本版覆盖 1.12.2 至 26.4.1，具体组合以版本支持表为准。旧版 Fabric 和 Quilt 要核对映射列，启动器可能需要 Legacy Fabric Intermediary 或 Ornithe Calamus。通用插件的目标清单不含 1.16，本次构建未运行 Spigot API 检查。

### 第二步，安装或升级

1. 停服。升级前先把原 JAR 和整个数据目录备份到服务器运行目录之外，包括已有的 `qlogin.key` 和 SQLite 附属文件。
2. 移走旧 JAR，放入新文件。模组数据目录是 `config/loginmod/`，Paper 数据目录是 `plugins/QLoginPaper/`。
3. 已有 `players.db`、`loginmod.db` 或 `qlogin.db` 时保留原文件名。同一数据目录只保留一个有效账号库。旧版 Paper 首次启动且没有 JSON 配置时，会读取旧 `config.yml` 里的超时、尝试次数和密码长度。
4. 限制外部访问后开服，在控制台输入 `qlogin status` 和 `qlogin doctor`。模组首次调用时可能仍在初始化，稍后再执行一次。
5. 用普通测试账号进服，注册后执行 `/account logout`，确认普通指令处于锁定状态。重新登录，再断线重连。若开启了免登录，还要单独检查受信任身份和二步验证。
6. 升级时再用已有测试账号登录并重启复查。需要回滚时先停服，另存当前数据，然后一起恢复原 JAR 和同一时间备份的完整数据目录。旧备份之后新增的数据需要单独核对。

## 玩家操作

尖括号内是占位说明，输入时替换成自己的内容并去掉尖括号。使用独立密码，避免与其他服务共用。客户端、代理或其他插件可能保留指令历史。

| 场景 | 命令 |
| --- | --- |
| 第一次注册 | `/register <密码> <确认密码>`，两次输入相同，默认 8 至 64 个字符，不含空格 |
| 登录 | `/login <密码>` |
| 提示二步验证 | `/login <六位动态码>` |
| 退出登录 | `/account logout` |
| 修改密码 | `/account password <旧密码> <新密码>` |
| 忘记密码 | 登录前执行 `/recover`，按下文步骤操作 |
| 查看绑定状态 | `/account status` |

`/reg` 是注册的简写，`/l` 和 `/log` 是登录的简写。默认倒计时 60 秒，最后 10 秒变红。所有验证步骤共用这段时间。登录前只处理注册、登录和找回密码相关命令，管理员也需要完成验证。

登录后输入 `/account` 查看当前可用操作。帮助与补全只列出当前状态可用的命令词，验证码、密码、邮箱和玩家名都要自行输入。`/logout`、`/changepassword`、`/changepw`、`/cpw`、`/loginmod` 及旧版邮箱、验证器命令在 1.2.x 内继续保留。旧密码若恰好是 `setup`、`confirm` 或 `disable`，请使用完整的 `/account totp setup <密码>`。

[短时重连](integrations.md#短时重连)默认关闭。仅当服主已配置可信直连、服务端明确检测到超时且身份复核通过时，才可能省去一次密码输入。已绑定验证器的玩家仍需输入新的动态码。

### 绑定邮箱与找回密码

服主需要先完成 [SMTP 设置](integrations.md)。登录后执行 `/account email bind <邮箱> <密码>`，保持在线并输入 `/account email verify <邮件验证码>`。用 `/account status` 确认绑定状态。需要解绑时使用 `/account email unbind <密码>`。

忘记密码时，在登录前输入 `/recover`。收到邮件后，在同一次连接中执行 `/recover <邮件验证码> <新密码> <确认密码>`，再用新密码登录。断线或配置重载成功后验证码失效。找回密码后仍需完成已开启的二步验证。

### 开启 TOTP 二步验证

1. 登录后输入 `/account totp setup <密码>`。将私密设置密钥添加到验证器，选择基于时间、SHA-1、六位数字、30 秒周期。
2. 在五分钟内输入 `/account totp confirm <动态码>`。设置密钥可能留在客户端日志中，避免截图、直播或分享。
3. 等待下一个动态码，再退出并重新登录。输入密码后按提示输入 `/login <动态码>`。已成功使用的时间步不能重复使用。
4. 关闭二步验证时，登录后输入 `/account totp disable <密码> <动态码>`。遗失设备请联系服主核实身份。

## 故障排查

| 现象 | 优先检查 |
| --- | --- |
| 启动报错 | 游戏和加载器版本、重复 JAR、Java 版本、数据目录写入权限、是否同时存在两个账号库 |
| 修改后没有变化 | 修改的是 `loginmod.json`，语言文件名和占位符正确，`qlogin reload` 返回成功 |
| 登录后仍有提示 | 是否还需输入动态码，设备与服务器时钟是否同步，当前码是否已用于绑定 |
| 收不到邮件 | [邮件配置](integrations.md)、绑定状态、冷却时间、垃圾邮件、当前连接是否已超时 |
| 身份冲突 | 先用 `qlogin info <玩家名>` 私下核对 UUID，检查正版模式、代理转发和 Floodgate 账号关联 |
| 密钥丢失 | 停服备份现状，找回原数据库对应的 `qlogin.key`。新建密钥无法恢复旧数据。 |

安全问题请走[私密报告](../../SECURITY.md)。普通问题[提交反馈](https://github.com/EpochcraftMC/QLogin/issues/new?template=bug_report.yml)时附上 JAR 文件名、游戏版本、加载器版本、Java 版本和复现步骤。请先遮盖密码、验证码、密钥、令牌、邮箱、玩家标识和 IP。不要上传账号数据库。
