# 服主配置与管理

[教程首页](README.md) · [全部配置项](../../core/src/main/resources/qlogin/CONFIG.md) · [邮箱与跨平台登录](integrations.md) · [迁移](migration.md)

## 先找到正确的文件

模组使用 `config/loginmod/`，Paper 使用 `plugins/QLoginPaper/`。首次初始化后可以看到以下文件。

| 文件 | 用途 |
| --- | --- |
| `loginmod.json` | 当前生效的配置 |
| `loginmod.defaults-1.2.json` | 新版默认值，方便对照旧配置 |
| `CONFIG-1.2.md` | 离线配置说明 |
| `lang/en_us.json`、`lang/zh_cn.json` | 英文和简体中文翻译 |
| `players.db`、`loginmod.db` 或 `qlogin.db` | 当前使用的账号数据库，三者选一 |
| `qlogin.key` | 首次保存需要加密的资料时创建，供邮箱和验证器密钥加解密使用 |

限制数据目录的访问权限。完整备份时一起保存数据库和密钥，另行保管受保护的密钥副本。不要把它们放进 Git 仓库。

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
java -cp plugins/QLogin-Paper-1.12.2-26.4.1-1.2.1.jar epochcraft.cn.qlogin.PasswordReset plugins/QLoginPaper Alex
```

```sh
java -cp mods/QLogin-1.2.1-fabric-1.21.11.jar epochcraft.cn.qlogin.PasswordReset config/loginmod Alex
```

4. 从第 2 步起五分钟内，在**服务端控制台**再次输入 `qlogin reset Alex`。看到成功回复后，所有旧连接都会断开，原有二步验证保留。仅收到待确认提示时密码仍未更改。
5. 用游戏外的私密渠道交接密码，并让账号所有者在确认不会记录敏感参数的环境中自行改密。

数据目录内的 `.qlogin-reset-*` 临时文件包含一次性请求或加盐的密码校验值。不要公开或备份这些文件。请求在使用、超时或服务关闭后清理，重启后旧请求失效。

### 检查指令日志

Paper 可能在 QLogin 收到事件之前记录玩家的原始命令。Paper 1.21.11 请检查 `spigot.yml` 中的 `commands.log`，Paper 26.4.1 请检查 `config/paper-global.yml` 中的 `logging.command-execution`。评估审计影响，关闭敏感指令记录后重启，用临时账号验证。还要单独检查代理、其他监听器、控制台录像和客户端历史。登录、注册、找回密码、邮箱与 TOTP 指令都可能包含敏感内容。
