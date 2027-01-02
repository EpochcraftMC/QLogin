# QLogin 1.2.2 快速上手

[下载正式版](https://github.com/EpochcraftMC/QLogin/releases/tag/1.2.2) · [查找服务端版本](../support-matrix.csv) · [完整中文教程](README.md)

**玩家**只需用原版客户端加入服务器，直接看[第一次登录](#第一次登录)。**服主**先按下表选择起点。请先保留控制台访问权限，在隔离副本上使用临时账号。

| 现在的情况 | 从哪里开始 |
| --- | --- |
| 新服第一次安装 | [选择安装包](#选择安装包) |
| 正在运行 QLogin 1.2.1 | [停服备份和替换 JAR](upgrade-1.2.2.md)。保留原账号库、文件名和配套密钥 |
| 正在运行其他登录系统 | [核对迁移来源](migration.md)。保留旧系统和原始数据的完整备份，先用副本做只读预览 |

> **验证范围**　1.2.2 共编译 180 个服务端安装包。正式构建未执行运行时、实服或升级回退测试。此前 Paper 1.18.2 事件冲突检查和 Forge 1.17.1 测试服安装未通过，本次未复验。下文列出服主可自行核对的预期行为。[构建记录](verification.md)

## 选择安装包

先看启动日志中的 Minecraft 版本、加载器和 Java 版本。以下用 **Minecraft 1.21.1** 举例。每台服务器只装一份，其他游戏版本请从[正式版下载页](https://github.com/EpochcraftMC/QLogin/releases/tag/1.2.2)选择对应文件。

| 服务端 | 安装文件 | 放在哪 | 数据目录 |
| --- | --- | --- | --- |
| Fabric | [Fabric 1.21.1](https://github.com/EpochcraftMC/QLogin/releases/download/1.2.2/QLogin-1.2.2-fabric-1.21.1.jar) | `mods/` | `config/loginmod/` |
| Quilt | [Quilt 1.21.1](https://github.com/EpochcraftMC/QLogin/releases/download/1.2.2/QLogin-1.2.2-quilt-1.21.1.jar) | `mods/` | `config/loginmod/` |
| Forge | [Forge 1.21.1](https://github.com/EpochcraftMC/QLogin/releases/download/1.2.2/QLogin-1.2.2-forge-1.21.1.jar) | `mods/` | `config/loginmod/` |
| NeoForge | [NeoForge 1.21.1](https://github.com/EpochcraftMC/QLogin/releases/download/1.2.2/QLogin-1.2.2-neoforge-1.21.1.jar) | `mods/` | `config/loginmod/` |
| Paper、Leaf、Spigot | [通用插件](https://github.com/EpochcraftMC/QLogin/releases/download/1.2.2/QLogin-Paper-1.12.2-26.4.1-1.2.2.jar) | `plugins/` | `plugins/QLoginPaper/` |

下载后，在文件所在目录核对 SHA-256。以下命令以 Fabric 为例，其他平台替换文件名。将结果与 [SHA256SUMS.txt](https://github.com/EpochcraftMC/QLogin/releases/download/1.2.2/SHA256SUMS.txt) 中同名文件的完整校验值对比。大小写可以不同，数字和字母必须逐位一致。

**Windows PowerShell**

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\QLogin-1.2.2-fabric-1.21.1.jar
```

**Linux**

```sh
sha256sum QLogin-1.2.2-fabric-1.21.1.jar
```

停服后放入文件，移走旧的 QLogin JAR。关闭对外入口后启动服务器，在**服务端控制台**逐行执行以下命令。模组首次初始化时如提示尚未就绪，稍后再执行。

```text
qlogin status
qlogin doctor
```

新服没有邮箱或验证器绑定时，密钥状态可能为 `unused`。已有加密绑定却提示找不到密钥时，先停服找回配套的 `qlogin.key`。不要覆盖原库或生成替代密钥。[诊断结果说明](server.md#只读诊断)

## 第一次登录

服主请先[检查指令日志](server.md#检查指令日志)。以下命令在**游戏内**输入，尖括号和其中的文字要换成自己的内容。选择本服专用密码，避免复用其他服务的密码。

1. 首次加入用 `/register <密码> <确认密码>`。已有账号用 `/login <密码>`。默认倒计时为 60 秒。
2. 若屏幕提示二步验证，输入 `/login <六位动态码>`。输入密码和动态码共用一次倒计时。
3. 登录成功后输入 `/account status` 查看绑定状态。输入 `/account` 可查看当前可用的操作。
4. 使用 `/account logout` 登出。再次登录后，检查能否正常移动、交互和乘车。

忘记密码时，已验证邮箱的玩家可以在登录前输入 `/recover`。保持连接，按[邮件找回步骤](README.md#绑定邮箱与找回密码)操作。无法收信时请私下联系服主，切勿在公开评论里粘贴验证码或账号资料。

## 换成中文并调整倒计时

打开数据目录下的 `loginmod.json`，只合并下列字段，保留其他设置。已有同名字段时直接修改原值。

```json
{
  "language": "zh_cn",
  "show_title": true,
  "show_action_bar": true,
  "show_countdown_bar": true,
  "login_timeout_seconds": 90
}
```

在控制台执行 `qlogin reload`。确认重载成功后重新加入，应看到中文标题和 90 秒倒计时。重载会清除尚未完成的绑定、找回和迁移预览。需要自定义文案时，参考[语言文件示例](server.md#制作自己的语言文件)。

## 开放服务器前

- [ ] 用普通测试账号和有管理权限的测试账号分别确认，未登录和等待动态码时普通命令、乘车与方块交互均受限。
- [ ] 完成认证后检查正常权限，用 `/account logout` 登出后再次检查。关闭自动登录与短时重连后，确认断线重连需要重新登录。
- [ ] 在服务器副本上重启一次，核对旧账号、语言和绑定状态。遇到数据异常先关闭入口，按[回退步骤](upgrade-1.2.2.md#四出错时回退)恢复同一时间的 JAR、数据库、配置和密钥。
- [ ] 需要基岩版时，按[基岩版验收步骤](integrations.md#开服前如何验收基岩版)用原生客户端单独确认。无法确认直接连接和身份来源时，保持短时重连关闭。

## 常见问题

| 遇到的情况 | 先做什么 |
| --- | --- |
| 玩家能输入密码，仍然不能行动 | 检查是否还在等待动态码。确认设备时钟准确，使用未用过的动态码 |
| 已登录玩家仍看到旧命令 | 1.2.x 保留旧别名。核对现有语言文件并查看[命令对照表](../command-design.md) |
| 管理员需要帮玩家重置密码 | 先核实归属，按[本机密码重置](server.md#本机密码重置)在私密终端操作，管理命令只写玩家名 |
| 导入预览里有拒绝项 | 对照[预览字段](migration.md#先预览)检查身份冲突和验证方式，处理后重新预览 |
| 连接超时后仍需要登录 | [短时重连](integrations.md#短时重连)默认关闭，正常离开、未验证身份和不支持超时识别的宿主仍走常规认证 |
| 需要在扩展中记录登录成功 | [订阅登录事件](developer.md)，在 1.2.2 中处理 `RECONNECT` 并检查是否完成了二步验证 |

普通兼容问题请附服务端版本、加载器、Java、JAR 文件名和脱敏现象。涉及账号安全时使用[私密报告](../../SECURITY.md)。请勿附上数据库、完整日志、密钥、密码、动态码或玩家身份信息。
