# 服主配置与管理

[教程首页](README.md) · [全部配置项](../../core/src/main/resources/qlogin/CONFIG.md) · [邮箱与跨平台登录](integrations.md) · [迁移](migration.md)

## 先找到正确的文件

模组使用 `config/loginmod/`，Paper 使用 `plugins/QLoginPaper/`。首次初始化后可以看到以下文件。

| 文件 | 用途 |
| --- | --- |
| `loginmod.json` | 当前生效的配置 |
| `loginmod.defaults-1.2.2.json` | 新版默认值，方便对照旧配置 |
| `CONFIG-1.2.2.md` | 离线配置说明 |
| `lang/en_us.json`、`lang/zh_cn.json` | 英文和简体中文翻译 |
| `players.db`、`loginmod.db` 或 `qlogin.db` | 当前使用的账号数据库，三者选一 |
| `qlogin.key` | 首次保存需要加密的资料时创建，供邮箱和验证器密钥加解密使用 |

限制数据目录的访问权限。完整备份时一起保存数据库和密钥，另行保管受保护的密钥副本。不要把它们放进 Git 仓库。

`qlogin reload` 成功后会清空未完成的邮箱和验证器绑定、邮件找回验证码、管理重置请求、迁移预览及短时重连资格。提醒玩家重新发起未完成的操作。已经绑定的邮箱和验证器保持生效。重载失败则沿用原设置。

## 改成中文并调整倒计时

把下面这些字段合并进现有 `loginmod.json`，保留其他配置。JSON 使用 UTF-8 和双引号，不能写注释或多余的末尾逗号。

```json
{
  "language": "zh_cn",
  "show_title": true,
  "show_action_bar": true,
  "show_countdown_bar": true,
  "login_timeout_seconds": 90,
  "kick_on_timeout": true,
  "reminder_seconds": 10
}
```

保存后在控制台执行 `qlogin reload`。重新进服，检查中文标题、指令提示和 90 秒倒计时。若提示重载失败，服务端会继续沿用上一次生效的配置。

- `show_title` 控制标题和副标题。`show_action_bar` 控制物品栏上方的信息，`show_countdown_bar` 控制十二格进度条。
- `reminder_seconds` 设为 0 可以关闭重复聊天提醒。
- 把超时设为 0 或关闭 `kick_on_timeout` 后，未登录玩家会持续受限，界面显示等待提示。

## 制作自己的语言文件

在 `lang/` 下新建 `my_server.json`，只填想改的项目。也可以复制已生成的语言文件再编辑。

```json
{
  "ui.login": "欢迎回到服务器",
  "ui.login_hint": "/login <密码>",
  "ui.countdown": "还剩 %d 秒",
  "ui.welcome": "欢迎回来，%s",
  "command.blocked": "请先完成登录。"
}
```

将 `loginmod.json` 里的 `language` 改成 `"my_server"`，无需文件扩展名。保存并执行 `qlogin reload`。自定义文件中缺少的条目会使用英文。保留原来的占位符和顺序，`%d` 代表数字，`%s` 代表文本，`%%` 显示百分号。

## 账号与访问限制

| 配置项 | 默认值 | 含义 |
| --- | --- | --- |
| `password_min_length` | 8 | 新密码最短长度 |
| `password_max_length` | 64 | 新密码最长长度，上限 256，旧客户端的指令长度可能更短 |
| `max_login_attempts` | 5 | 同时按账号和来源 IP 记录，重连仍生效，设为 0 会取消此保护 |
| `ban_duration_seconds` | 300 | 从最后一次失败开始计算的冷却秒数，最短 1 秒 |
| `totp_enrollment` | true | 允许新增验证器，关闭后已有二步验证仍有效 |

代理隐藏真实来源时，多名玩家可能共享一个 IP 限制。离线连接上的服务端认证本身无法为传输过程提供加密。先审查代理、日志和访问控制，再使用真实账号。

## 管理命令速查

控制台直接输入下面的命令。游戏内需先登录并加上 `/`。Paper 使用 `qlogin.admin` 权限，模组要求最高指令权限。旧的 `loginmod` 别名仍可用。

| 控制台命令 | 效果 |
| --- | --- |
| `qlogin status` | 查看已认证人数与连接数 |
| `qlogin doctor` | 只读检查数据库、密钥和当前身份策略，见[只读诊断](#只读诊断) |
| `qlogin reload` | 重载配置和翻译 |
| `qlogin info <玩家名>` | 查看 UUID、账号时间和绑定状态 |
| `qlogin lock <玩家名>` | 锁定该账号的活动连接，要求重新登录 |
| `qlogin reset <玩家名>` | 仅控制台。发起或确认[本机密码重置](#本机密码重置) |
| `qlogin unregister <玩家名>` | 删除账号及其绑定信息并断开连接，操作前先备份 |
| `qlogin clear2fa <玩家名>` | 仅控制台。独立核实账号所有权后解除二步验证并断开该账号连接 |
| `qlogin migrate preview <来源>` | 仅控制台。全部玩家离线后预览迁移 |
| `qlogin migrate apply <来源>` | 仅控制台。备份目标库并执行迁移 |

临时要求玩家重新验证时使用 `lock`。注销账号会删除数据。有关来源和冲突处理请参阅[迁移教程](migration.md)。

## 本机密码重置

1. 先在游戏外核实账号所有权。确保只有运行服务器的系统账号能访问数据目录。没有私密终端时不要继续。
2. 在**服务端控制台**输入 `qlogin reset Alex`，不附带密码。一次只允许一个待处理请求。`resetpassword` 遵守相同限制。游戏内管理员也无法通过命令直接重置。
3. 在服务器根目录另开一个**本机终端**，以运行服务器的系统账号执行下方对应命令。请替换为实际 JAR 文件名、目录和玩家名。按提示输入两次新密码，终端不会回显字符。不要将密码拼入命令行或通过管道传入。

```sh
java -cp plugins/QLogin-Paper-1.12.2-26.4.1-1.2.2.jar epochcraft.cn.qlogin.PasswordReset plugins/QLoginPaper Alex
```

```sh
java -cp mods/QLogin-1.2.2-fabric-1.21.11.jar epochcraft.cn.qlogin.PasswordReset config/loginmod Alex
```

4. 从第 2 步起五分钟内，在**服务端控制台**再次输入 `qlogin reset Alex`。看到成功回复后，所有旧连接都会断开，原有二步验证保留。仅收到待确认提示时密码仍未更改。
5. 用游戏外的私密渠道交接密码，并让账号所有者在确认不会记录敏感参数的环境中自行改密。

数据目录内的 `.qlogin-reset-*` 临时文件包含一次性请求或加盐的密码校验值。不要公开或备份这些文件。请求在使用、超时或服务关闭后清理，重启后旧请求失效。

### 检查指令日志

Paper 可能在 QLogin 收到事件之前记录玩家的原始命令。Paper 1.21.11 请检查 `spigot.yml` 中的 `commands.log`，Paper 26.4.1 请检查 `config/paper-global.yml` 中的 `logging.command-execution`。评估审计影响，关闭敏感指令记录后重启，用临时账号验证。本机测试所用的 Velocity 4.4.2 在 `velocity.toml` 的 `[advanced]` 下设置了 `log-command-executions = false`。还要单独检查代理插件、其他监听器、控制台录像和客户端历史。登录、注册、找回密码、邮箱与 TOTP 指令都可能包含敏感内容。

## 只读诊断

在控制台输入 `qlogin doctor`，或由已登录且具备管理权限的玩家执行 `/qlogin doctor`。它只检查两张表是否可读，并用磁盘上的密钥抽查一条加密记录，不创建账号和密钥。

| 结果 | 处理 |
| --- | --- |
| `unused`、`readable-unused` | 没有加密绑定记录，可能尚未生成密钥 |
| `sample-ok` | 抽查解密成功，继续定期备份数据库与密钥 |
| `missing-restore-backup`、`check-backup`、`unchecked` | 暂停维护，核实权限和密钥，必要时恢复成套备份 |
| 代理需核对 | QLogin 没有受信代理列表，请在服务端另外核验转发、身份来源和后端隔离 |

诊断还会显示当前登录策略、是否开放验证器绑定和邮件开关。诊断不能代替全库验证或迁移演练。

新版默认配置包含 `"config-version": 1`。没有该字段的旧文件显示为 `legacy`，缺省选项在内存中补齐，旧 JSON、翻译和说明文件保持不变。遇到未知版本时启动会被阻止，在线重载失败时沿用原配置。请对照同版本备份和新版示例检查。

## 1.2.2 账号菜单和短时重连

玩家登录后输入 `/account`，可查看符合其账号状态的操作。管理入口仍为 `/qlogin`，`/loginmod` 可继续使用。游戏内管理员不能执行控制台专用的重置、清除验证器和迁移操作。补全只提供命令词，不会列出玩家名或秘密值。

| 配置项 | 默认值 | 作用 |
| --- | --- | --- |
| `reconnect_grace_minutes` | 0 | 超时后的一次性重连窗口，整数 0 至 5 分钟 |
| `reconnect_trusted_direct` | false | 仅在服主确认网络直连且宿主能验证身份时启用 |

[短时重连教程](integrations.md#短时重连)说明限制与验收方法。旧版语言文件中的命令提示会保留，服主可按需对照新版 `lang` 提示更新。未定义的新键会回退到内置翻译。
