# 从 AuthMe 或其他登录插件迁移

[教程首页](README.md) · [服主配置](server.md) · [英文迁移指南](../migration.md)

原有 QLogin 用户直接按[升级步骤](README.md#安装与升级)操作。下面以其他登录方案迁入 QLogin 为例。

## 准备数据

1. 停止原服务器，备份原登录系统和目标 QLogin 的完整数据目录。先在隔离的测试服演练。
2. 核对 UUID 的生成方式、原始玩家名及大小写。记录旧系统的封禁、验证器和额外限制，单独安排迁移。保留原访问控制，直到相关要求已在新环境生效。
3. 在 QLogin 数据目录内建立 `import/`，把一致的数据库副本或导出文件放入其中。模组示例为 `config/loginmod/import/authme.db`，Paper 示例为 `plugins/QLoginPaper/import/authme.db`。
4. 保持外部访问关闭，启动 QLogin，确认所有玩家都已离线。在服务端控制台操作。

| 来源 | 文件 | 身份处理 |
| --- | --- | --- |
| `authme` | `import/authme.db` | AuthMe SQLite，需要标准 UUID |
| `authme-offline` | `import/authme.db` | 保留已有 UUID，缺失时根据原始玩家名生成离线 UUID，仅用于匹配的离线身份体系 |
| `csv` | `import/accounts.csv` | 其他提供方的兼容导出，每行必须带 UUID |

AuthMe 使用 `authme` 表，需要 `username` 和 `password` 字段。存在非空 `realname` 时优先使用它。使用 `authme` 时必须有有效的 `uuid`。已检测到验证器的记录会被拒绝，旧邮箱不会自动标记为已验证。

其他登录系统可以导出 UTF-8 无 BOM 的 CSV。字段不用引号，每行一个账号，首行必须完全一致。

```text
uuid,username,password_hash
```

每个文件最多 250,000 条。只允许导入受支持的哈希，禁止填写明文密码。兼容 AuthMe `$SHA$`、BCrypt 2a/2b/2y（成本参数 04 至 14）、旧 QLogin 组合盐、旧 Paper 加盐 SHA-256 和 QLogin PBKDF2。原 BCrypt 密码超过 72 个 UTF-8 字节时，请先在原系统重置。

## 先预览

有标准 UUID 的 AuthMe 数据库可以执行

```text
qlogin migrate preview authme
```

例如 120 条记录的预览可能是 `Preview eligible=117 existing=3 rejected=0 resetRequired=0`。

| 字段 | 含义 |
| --- | --- |
| `eligible` | 可以新增的账号数 |
| `existing` | 同名且 UUID 匹配的现有账号数，保留目标库记录 |
| `rejected` | 无效身份、重复、冲突、已检测到验证器或不支持的密码记录 |
| `resetRequired` | 拒绝记录中密码格式不受支持的数量，已包含在 `rejected` 中 |

只要有一条被拒绝，整批就不会写入。先排查冲突、身份和密码格式，再重新预览。不要为通过预览而丢弃原来的二步验证要求。

## 执行并复查

确认数量正确且没有拒绝记录后，再执行

```text
qlogin migrate apply authme
```

其他来源将两条命令末尾的 `authme` 一起换成 `authme-offline` 或 `csv`。执行时会重新读取文件，把目标数据库备份到 `backups/`，然后在事务中写入。

1. 核对导入数量和备份文件名。用 `qlogin info <玩家名>` 检查测试账号。
2. 用测试账号的原密码登录，再断线重连。旧密码格式会在正确验证后升级。
3. 确认 UUID、权限和额外验证策略符合预期，再开放访问。验证完成后妥善清理临时导入副本。
4. 需要回滚时停服，另存当前数据，然后恢复原 JAR 和同一时间备份的整个数据目录。保留原始备份，直到确认所有账号都能正常使用。
