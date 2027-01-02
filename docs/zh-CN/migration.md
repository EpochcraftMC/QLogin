# 从 AuthMe 或其他登录插件迁移

[教程首页](README.md) · [服主配置](server.md) · [英文迁移指南](../migration.md)

原有 QLogin 用户直接按[1.2.0 升级与回退指南](upgrade-1.2.1.md)或[旧版升级步骤](README.md#安装与升级)操作。下面以其他登录方案迁入 QLogin 为例。

## 13 个来源的支持情况

请先核对[来源版本、字段、身份规则和验收记录](../migration-sources.md)。目前仅 AuthMe 的部分 SQLite 格式通过原生迁移验证。能自行整理成 CSV 并不代表 QLogin 已支持该产品的所有数据。

| 来源 | 状态 | 使用限制 |
| --- | --- | --- |
| AuthMeReloaded 6.1.0 | 部分支持 | Paper 构建 2795，离线 SQLite，SHA256、BCRYPT 和 BCRYPT2Y。其他账号体系和 MySQL 未实测 |
| LibreLogin、LibreLoginNext、OpeNLogin | 待核验 | 需核对代理身份、大小写、二步验证和邮箱 |
| HLogin、nLogin | 不支持 | 缺少对应版本的可验证完整导出及样本 |
| AuthCore、EasyAuth、DirectAuth、MixAuth、LoongAuth、SimpleAuth、BeaconAuth | 待核验 | 已查阅存储与身份字段，尚无原生适配器 |

在 Minecraft 1.21.11 的 Paper、Fabric、Quilt、Forge、NeoForge 测试服上，分别使用上面三种 AuthMe 格式执行了共 15 组导入验证。每组都检查了原始名字、离线 UUID、源文件未变、原密码可登录及登录后密码存储升级。未测试外部权限插件或真实基岩版身份。

## 准备数据

1. 停止原服务器，备份原登录系统和目标 QLogin 的完整数据目录。先在隔离的测试服演练。
2. 核对 UUID 的生成方式、原始玩家名及大小写。记录旧系统的封禁、验证器和额外限制，单独安排迁移。保留原访问控制，直到相关要求已在新环境生效。
3. 在 QLogin 数据目录内建立 `import/`，把一致的数据库副本或导出文件放入其中。模组示例为 `config/loginmod/import/authme.db`，Paper 示例为 `plugins/QLoginPaper/import/authme.db`。
4. 保持外部访问关闭，启动 QLogin，确认所有玩家都已离线。在服务端控制台操作，限制数据目录、控制台和日志的访问权限。
5. MySQL、MariaDB 等数据库只能由管理员制作一致的离线导出，再按下方格式审核三列 CSV。不能直接导入 SQL 脚本、连接生产库或把数据库文件改名为 `authme.db`。CSV 不含二步验证、封禁和权限。转换前单独核对这些限制，在新服验证完毕后再开放访问。

| 来源 | 文件 | 身份处理 |
| --- | --- | --- |
| `authme` | `import/authme.db` | AuthMe SQLite，需要标准 UUID |
| `authme-offline` | `import/authme.db` | 保留已有 UUID，缺失时根据原始玩家名生成离线 UUID，仅用于匹配的离线身份体系 |
| `csv` | `import/accounts.csv` | 其他提供方的兼容导出，每行必须带 UUID |

AuthMe 使用 `authme` 表，需要 `username` 和 `password` 字段。存在非空 `realname` 时优先使用它，与 `username` 的拼写只允许大小写不同。使用完整、已关闭的独立 SQLite 副本。如果存在 WAL、SHM 或回滚日志，应重新制作一致性快照，禁止手工丢弃附属文件。AuthMe 来源仅识别指定的 AuthMe SHA 和 BCrypt 格式。额外的正版 UUID、在线 UUID、Floodgate UUID 或 XUID 需要人工确认，不自动映射。使用 `authme` 时必须有有效的 `uuid`。已检测到验证器的记录会被拒绝，旧邮箱不会自动标记为已验证。

其他登录系统可以导出 UTF-8 无 BOM 的 CSV。字段不用引号，每行一个账号，首行必须完全一致。

```text
uuid,username,password_hash
```

每个文件最多 250,000 个账号、256 MiB。CSV 每行最多 512 个字符，含回车符。只允许导入受支持的哈希，禁止填写明文密码。兼容 AuthMe `$SHA$`、BCrypt 2a/2b/2y（成本参数 04 至 14）、旧 QLogin 组合盐、旧 Paper 加盐 SHA-256 和 QLogin PBKDF2。原 BCrypt 密码超过 72 个 UTF-8 字节时，请先在原系统重置。

## 先预览

有标准 UUID 的 AuthMe 数据库可以执行

```text
qlogin migrate preview authme
```

例如 120 条记录的预览摘要可能是 `Preview eligible=117 existing=3 rejected=0 resetRequired=0`。

| 字段 | 含义 |
| --- | --- |
| `eligible` | 可以新增的账号数 |
| `existing` | 同名且 UUID 匹配的现有账号数，保留目标库记录 |
| `rejected` | 无效身份、重复、冲突、已检测到验证器或不支持的密码记录 |
| `resetRequired` | 拒绝记录中密码格式不受支持的数量，已包含在 `rejected` 中 |
| `uuidConflict` / `nameConflict` | UUID 对应其他名字，或名字对应其他 UUID |
| `caseDifference` / `duplicate` | 大小写差异或来源内重复，核对所有相关记录 |
| `unknownHash` / `old2FA` | 不支持的密码格式或已有二步验证 |
| `manual` | 无效字段、身份信息矛盾或缺失，需人工核对 |

每行可以有多个原因，拒绝总数按行去重。控制台最多显示 12 条记录的编号和原因，`lineN` 指 CSV 实际行号（表头为第 1 行），`rowidN` 指 SQLite 行 ID，`omitted` 为其余拒绝数。QLogin 不另存报告文件。宿主可能保存控制台输出，请限制日志访问并设置较短的保留期限。

只要有一条被拒绝，整批就不会写入。先排查冲突、身份和密码格式，再重新预览。不要为通过预览而丢弃原来的二步验证要求。

## 执行并复查

确认数量正确且没有拒绝记录后，再执行

```text
qlogin migrate apply authme
```

其他来源将两条命令末尾的 `authme` 一起换成 `authme-offline` 或 `csv`。通过预览且存在可新增记录时，十分钟内只能执行一次。重新预览会替换旧结果，每次尝试执行都会使预览失效。玩家进入、重载、重启、切换来源、源文件或目标数据变化后需要重新预览。执行时会重新读取副本、核对 SHA-256 和逐行处理结果，再创建备份并在事务中写入。匹配的已有账号保留目标服原密码和验证器。写入失败时整批回滚。

自动备份 `backups/before-import-…/` 保留原数据库文件名和已有的 `qlogin.key`。密钥无法读取已绑定信息时阻止导入。仍需保留停服时保存的完整备份，自动备份不含配置和权限文件。

1. 核对导入数量和备份文件名。用 `qlogin info <玩家名>` 检查测试账号。
2. 用测试账号的原密码登录，再断线重连。旧密码格式会在正确验证后升级。
3. 确认 UUID、权限和额外验证策略符合预期，再开放访问。验证完成后妥善清理临时导入副本。
4. 需要回滚时停服，另存当前数据，然后恢复原 JAR 和同一时间备份的整个数据目录。保留原始备份，直到确认所有账号都能正常使用。
