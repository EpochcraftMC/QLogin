# QLogin 1.1.0 上传说明

ZIP 用来整理文件。请先解压，再逐个上传相应 JAR。为避免玩家误装，不要把所有加载器的文件作为同一版本的附件一起发布。

## 选择文件

1. 在 `Modrinth-upload.csv` 按 `loader` 和 `minecraft` 筛选。每行的 `file` 是归档内路径，`suggested_version` 是便于区分构建的建议版本号。
2. 模组文件只选择文件名中的加载器和精确游戏版本。服务端安装，客户端无需单独安装 QLogin。不要给 Quilt 构建同时勾选 Fabric，反之亦然。
3. 对旧版本，在版本说明中写明 `mapping` 所列环境。Legacy Fabric 和 Ornithe Calamus 需要匹配的启动配置。请按实际测试结果选择发布渠道，尤其是早期适配和使用 Beta 加载器的目标。
4. Paper 使用独立的插件文件。清单中的多个游戏版本以竖线分隔，表示同一个插件做过 API 检查的版本。1.16 未单独验证。请按实际开服测试结果选择兼容标签。
5. 在上传前对照 `SHA256SUMS.txt` 检查文件。Windows 可在解压目录使用以下命令查看指定 JAR 的 SHA-256。

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath .\Fabric\QLogin-1.1.0-fabric-26.4.1.jar
```

| 示例文件 | 建议版本号 | 选择的平台 |
| --- | --- | --- |
| `Fabric/QLogin-1.1.0-fabric-26.4.1.jar` | `1.1.0-fabric-26.4.1` | Fabric 26.4.1 |
| `Quilt/QLogin-1.1.0-quilt-26.4.1.jar` | `1.1.0-quilt-26.4.1` | Quilt 26.4.1 |
| `Forge/QLogin-1.1.0-forge-26.4.1.jar` | `1.1.0-forge-26.4.1` | Forge 26.4.1 |
| `NeoForge/QLogin-1.1.0-neoforge-26.4.1.jar` | `1.1.0-neoforge-26.4.1` | NeoForge 26.4.1 |
| `Paper/QLogin-Paper-1.12.2-26.4.1-1.1.0.jar` | `1.1.0-paper` | Paper / Spigot |

## 可用于版本页面的更新说明

QLogin 1.1.0 为服务端提供注册、登录、登出和修改密码。登录前只接受 `/login`、`/l`、`/log`、`/register` 和 `/reg`。管理员也需要先登录，登出或断线后会恢复限制。

模组版新增 Quilt 构建和 `/loginmod status`，提供中英文提示、超时踢出和登录失败临时 IP 限制。兼容两种旧 SQLite 表结构，成功验证后升级旧密码记录。

Paper 插件使用独立配置和账号数据库。升级前请停服并备份原有数据。每台服务器只安装与平台匹配的一个文件。
