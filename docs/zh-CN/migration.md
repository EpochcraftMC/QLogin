# 从 AuthMe 或其他登录插件迁移

[教程首页](README.md) · [服主配置](server.md) · [英文迁移指南](../migration.md)

已有 QLogin 账号库的服主请看[从 1.2.1 升级到 1.2.2](upgrade-1.2.2.md)，直接沿用原库。下文适用于从其他登录系统迁入。

## 13 个来源的支持情况

1.2.2 可读取 9 种受限的 SQLite 布局，另有 2 种专用离线导出，2 种尚不支持。请先核对[来源版本、字段和身份规则](../migration-sources.md)。新增格式以合成数据库和导出样本验证，尚未验证真实生产数据库或第三方权限系统。下表文件均放在 QLogin 数据目录的 `import/` 下。

| 来源与版本 | 来源参数 | 文件和限制 |
| --- | --- | --- |
| AuthMeReloaded 6.1.0 | `authme` 或 `authme-offline` | `authme.db`。Paper 构建 2795，SQLite 的 SHA256、BCRYPT、BCRYPT2Y 子集 |
| LibreLogin 0.24.0 | `librelogin` | `librelogin.db`，原始 UUID，分离式盐与摘要，仅指定 BCrypt 或 Argon2id 参数 |
| LibreLoginNext 0.26.8 | `libreloginnext` | `libreloginnext.db`，完整密码记录，不能带额外恢复方式或 Discord 绑定 |
| OpeNLogin 2.0.0-alpha.0 | `openlogin-offline` | `openlogin.db`，核对原始名字与小写键，按标准离线 UUID 生成 |
| AuthCore 1.0.3 | `authcore` | `authcore.db`，离线模式，不接受锁定、设备信任及额外验证 |
| EasyAuth 4.0.0-SNAPSHOT | `easyauth` | `easyauth.db`，v1 离线数据，拒绝强制 UUID、OTP、通行密钥和未知字段 |
| DirectAuth 1.3.2 | `directauth-offline` | `directauth.db` 和 `directauth-names.csv`，数据库结构版本 2 |
| LoongAuth 1.1.1 | `loongauth` | `loongauth.db`，结构版本 2、原始名字和小写键一致，无待处理的密码重置 |
| SimpleAuth 1.7.0 | `simpleauth-offline` | `simpleauth.db` 和 `simpleauth-names.csv`，核对原始大小写与离线 UUID |
| MixAuth 1.4.0 | `mixauth-export` | 专用 H2 导出的 `mixauth.csv`，要求离线模式，锁定或别名会阻止导入 |
| BeaconAuth 模组 1.0.0、服务 0.1.0 | `beaconauth-export` | 专用 `beaconauth.csv`，要求世界身份映射双向一致、仅密码登录 |
| HLogin、nLogin | 暂不支持 | 缺少适用版本的授权格式及完整样本 |

1.2.1 历史记录中，三个 AuthMe 格式曾在 1.21.11 的 Paper、Fabric、Quilt、Forge 和 NeoForge 上做过 15 组实服导入。该记录仅供对照。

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

## 身份表和专用离线导出

需要姓名对照表的两个来源都使用 UTF-8 无 BOM，表头为 `uuid,username`。每个源账号一行，第一列为后端已核实的标准离线 UUID，第二列为玩家原始大小写。不可从小写键猜测原名。漏行、重复、未使用记录和映射不一致都会阻止导入。预览后替换任一文件都要重新预览。

- MixAuth 用与原服一致的 H2 2.4.240 工具打开受信任的停服副本，指定只读和仅打开已存在的数据库（`ACCESS_MODE_DATA=r`、`IFEXISTS=TRUE`）。在私有空目录运行[导出脚本](../../tools/export-mixauth.sql)，H2 在当前目录写入 `mixauth.csv`。请先确认没有同名文件，避免覆盖。将结果复制到 `import/`，保留六列格式和引号。使用 `qlogin migrate preview mixauth-export`。
- BeaconAuth 使用同一时间的服务端 SQLite 副本及世界目录的 `beaconauth-identities.json`。在源码目录用 Python 3.10 以上运行 `python tools/export_beacon.py service.db beaconauth-identities.json beaconauth.csv`。[导出工具](../../tools/export_beacon.py)核对世界版本 1 的双向映射，已有输出、映射变更、改名冲突、关联邮箱、Mojang、OAuth 或通行密钥时停止。复制结果到 `import/`，保留最后一列的引号。使用 `qlogin migrate preview beaconauth-export`。

导出文件包含敏感密码记录，应与数据库同等保护。不要用电子表格重新保存。不要为通过预览而删除验证方式或跳过冲突账号。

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

其他来源将两条命令末尾的 `authme` 一起换成上表对应的来源参数。通过预览且存在可新增记录时，十分钟内只能执行一次。重新预览会替换旧结果，每次尝试执行都会使预览失效。玩家进入、重载、重启、切换来源、源文件或目标数据变化后需要重新预览。执行时会重新读取副本、核对 SHA-256 和逐行处理结果，再创建备份并在事务中写入。匹配的已有账号保留目标服原密码和验证器。写入失败时整批回滚。

自动备份 `backups/before-import-…/` 保留原数据库文件名和已有的 `qlogin.key`。密钥无法读取已绑定信息时阻止导入。仍需保留停服时保存的完整备份，自动备份不含配置和权限文件。

1. 核对导入数量和备份文件名。用 `qlogin info <玩家名>` 检查测试账号。
2. 用测试账号的原密码登录，再断线重连。旧密码格式会在正确验证后升级。
3. 确认 UUID、权限和额外验证策略符合预期，再开放访问。验证完成后妥善清理临时导入副本。
4. 需要回滚时停服，另存当前数据，然后恢复原 JAR 和同一时间备份的整个数据目录。保留原始备份，直到确认所有账号都能正常使用。
