# 邮箱与跨平台登录

[教程首页](README.md) · [服主配置](server.md) · [迁移账号](migration.md)

## 正版与基岩版

QLogin 依赖服务端已完成的身份验证。首次配置时保持三个开关关闭，确认身份来源可信后再分项开启。

| 开关 | 默认值 | 开启后的行为 |
| --- | --- | --- |
| `premium_auto_login` | false | 接受在线模式服务端已验证的 Java 正版身份作为第一步验证 |
| `floodgate_auto_login` | false | 接受本地 Floodgate API 确认的基岩版身份作为第一步验证 |
| `require_verified_identity` | false | 只允许已验证的 Java 或 Floodgate 身份进入。普通离线账号即使知道密码也无法进入 |

1. 原版 Java 正版服先确认 `online-mode=true`，并确认实际负责认证的服务端提供可信的玩家资料。仅凭转发的名字不能证明正版身份。
2. Geyser 玩家可以使用普通注册和登录命令。需要基岩版免登录时，在后端安装匹配的 Floodgate 并正确配置受信任的转发。确认本地 API 能识别连接。只检测到 Geyser 时仍需正常登录。
3. 在 `loginmod.json` 中合并下列示例。此示例仅对确认身份的 Floodgate 玩家开启免密码，其他玩家仍可使用密码。

```json
{
  "premium_auto_login": false,
  "floodgate_auto_login": true,
  "require_verified_identity": false
}
```

4. 执行 `qlogin reload` 后重新连接。分别测试普通玩家、受信任身份以及开启了二步验证的账号。免密码仍然需要通过已绑定的验证器。
5. 开启强制身份验证前，保留控制台访问权限，确认所有预期玩家均能进入。更改正版模式、代理转发或 Floodgate 账号关联可能改变 UUID，需提前核对账号归属。

### 开服前如何验收基岩版

用隔离测试服和专用测试账号。记录基岩版客户端、服务端构建号、Geyser 和 Floodgate 版本、代理转发方式、QLogin 文件哈希以及是否有 OP 权限。不要记录账号身份信息或凭据。

1. 先关闭两个自动登录开关。用基岩版客户端进服，在登录前尝试乘坐矿车、船、马，破坏方块并执行无关指令。核对服务端的乘客列表、位置、背包和方块状态。
2. 完成登录，确认可以正常操作。乘坐时执行 `/logout`，检查角色是否离开载具。再次登录，乘车断线后重连，确认上个连接的登录状态没有沿用。
3. 换成已绑定验证器的 OP 账号。只输完密码时应保持限制，输入有效动态码后应恢复正常操作。
4. 只开启准备使用的身份验证选项，再次进服。受信任的身份可以跳过密码，已绑定的动态码仍然必填。用普通未验证连接做对照，每条代理线路都单独检查。

每项记录通过、失败或未测。[实服记录表](../server-checks.csv)列出了加载 Geyser 时使用的 Java 客户端。基岩版客户端的结果需单独记录。

## 启用邮箱绑定和找回

准备支持 TLS、可验证发件人、支持 PLAIN 或 LOGIN 的 SMTP 账号。把以下字段合并进 `loginmod.json`，将示例域名、账号和发件人替换为服务商给出的实际值。

```json
{
  "email_enabled": true,
  "smtp_host": "smtp.example.org",
  "smtp_port": 465,
  "smtp_security": "TLS",
  "smtp_from": "noreply@example.org",
  "smtp_username": "noreply@example.org",
  "smtp_password_env": "QLOGIN_SMTP_PASSWORD",
  "email_code_seconds": 300,
  "email_cooldown_seconds": 60,
  "login_timeout_seconds": 180
}
```

1. 在服务器面板或系统服务管理器中为 Minecraft 服务进程设置环境变量 `QLOGIN_SMTP_PASSWORD`，其值为 SMTP 凭据。JSON 里只写变量名，避免在命令行、日志和截图中暴露实际值。
2. 按服务商说明选择隐式 TLS 或强制 STARTTLS。常见组合为 `TLS` 配 465 端口，`STARTTLS` 配 587 端口。主机名要与证书一致。
3. 重启服务端，使进程读取环境变量。仅重载配置无法更新现有进程的环境变量。
4. 用测试账号登录，按[玩家操作](README.md#玩家操作)完成邮箱绑定。执行 `/account status` 检查结果。退出后输入 `/recover`，完成重置并用新密码登录。
5. 测试断线后旧验证码失效，验证器依然生效，并妥善备份新生成的 `qlogin.key`。

邮件验证码默认有效期 300 秒，可配置范围为 30 至 1800 秒。默认冷却时间 60 秒，同时按账号、来源 IP 和收件地址限制。登录倒计时先到期时，验证码会随连接断开而失效。收不到邮件时，检查绑定是否完成、垃圾邮件、SMTP 证书和服务端进程是否已读取环境变量。
