# QLogin 1.1.0

QLogin 为 Minecraft 独立服务端提供注册、登录、改密和退出登录。未登录的玩家只能使用登录和注册命令，管理员也需要先登录。断线重连或执行 `/logout` 后会重新验证。

[支持矩阵](docs/support-matrix.csv) · [Paper API 明细](docs/paper-api.csv) · [构建记录](docs/verification.md) · [Modrinth 上传说明](MODRINTH.md)

## 选择安装包

每台服务器只安装一个与服务端匹配的 JAR。先停服并备份数据，移走旧版 QLogin，再放入新文件。不要把 ZIP 或多个加载器的 JAR 一起放进服务器。

| 平台 | 安装位置 | 1.1.0 构建范围 | JAR 数 |
| --- | --- | --- | ---: |
| Fabric | `mods/` | 1.12.2 至 26.4.1 的 54 个正式版，含早期映射 | 54 |
| Quilt | `mods/` | 同一批 54 个正式版，含 Ornithe 映射 | 54 |
| Forge | `mods/` | 区间内 46 个版本，另保留 11 个更早的旧目标 | 57 |
| NeoForge | `mods/` | 1.20.1 起列入矩阵的 25 个版本，含部分 Beta | 25 |
| Paper / Spigot | `plugins/` | 一个基于 Bukkit API 的跨版本插件，目标范围 1.12.2 至 26.4.1 | 1 |

例如 26.4.1 的 Fabric 服务端使用 `QLogin-1.1.0-fabric-26.4.1.jar`，Paper 服务端使用 `QLogin-Paper-1.12.2-26.4.1-1.1.0.jar`。Java 版本按游戏与加载器要求选择。支持矩阵的 `game_java` 和 `jar_target_java` 分别记录游戏的 Java 版本与 QLogin 自身的编译目标。

- **Fabric / Quilt** 使用 Fabric Loader 0.20.1 或 Quilt Loader 0.30.2 做预启动检查。QLogin 本身不依赖 Fabric API 或 QSL。
- **早期版本** 需要使用匹配的启动环境。Fabric 1.12.2 和 1.13.2 采用 Legacy Fabric Intermediary，Fabric 1.13 和 1.13.1 以及 Quilt 1.12.2 至 1.13.2 采用 Ornithe Calamus。预启动验证显式提供了这些映射。普通安装器未必能为旧版本自动配置它们。
- **Forge / NeoForge** 请按矩阵的 `build_dependency` 选择加载器。未收录的组合没有提供构建。Forge 1.17 之前通过事件接口适配，移动限制以水平位置回退为主。
- **Paper** 一个 JAR 对照 53 个 Spigot API 版本检查了 Bukkit 引用。1.16 没有单独的 API 检查结果。为兼容 1.12.2，插件未声明 `api-version`，新版服务端可能提示旧版插件警告。

## 命令

| 命令 | 可用时机 | 用途 |
| --- | --- | --- |
| `/register <密码> <确认密码>`，简写 `/reg` | 未登录 | 注册并自动登录 |
| `/login <密码>`，简写 `/l`、`/log` | 未登录 | 登录已有账号 |
| `/logout` | 登录后 | 退出并立即恢复限制 |
| `/changepassword <旧密码> <新密码>`，简写 `/changepw`、`/cpw` | 登录后 | 修改密码 |

未登录时只处理上表前两行列出的五个命令名。聊天、移动和常见交互也会受限，具体事件范围随平台而异。密码参数不要使用空格。请避免在聊天、代理或管理插件中记录包含密码的命令。

### 模组管理命令

已登录并具有 4 级管理权限的玩家可执行以下命令。支持控制台的适配器可直接输入命令并省略开头的斜杠。Fabric 和 Quilt 1.12.2 没有控制台命令树，使用游戏内已登录管理员执行。Paper 插件只提供上面的玩家命令。

| 命令 | 用途 |
| --- | --- |
| `/loginmod status` | 显示已登录人数和在线会话数 |
| `/loginmod reload` | 重读模组配置和语言文件 |
| `/loginmod info <玩家名>` | 查看账号记录，含 IP 等隐私信息 |
| `/loginmod resetpassword <玩家名> <新密码>` | 重设密码，并要求该玩家重新登录 |
| `/loginmod unregister <玩家名>` | 删除注册记录并断开该账号的在线连接，操作前先备份 |

## 配置与升级

**模组** 在首次处理玩家或管理命令时创建 `config/loginmod/loginmod.json`。默认登录时限 60 秒，启用超时踢出。密码长度为 4 至 32 个字符。同一 IP 登录失败达到 5 次后临时限制 300 秒，计数保存在内存中。使用代理服时请确认后端能获得正确的玩家 IP。

| 配置项 | 默认值 |
| --- | --- |
| `login_timeout_seconds` / `kick_on_timeout` | `60` / `true` |
| `max_login_attempts` / `ban_duration_seconds` | `5` / `300` |
| `password_min_length` / `password_max_length` | `4` / `32` |
| `language` | `zh_cn`，可改为 `en_us` |

升级前停服并备份整个 `config/loginmod/`。新安装默认使用 `players.db`。已有 `loginmod.db` 时可继续使用对应旧表结构。若两份库同时存在，认证会暂停，请备份后确认使用哪一份，将另一份移出该目录。支持的旧密码记录会在成功验证后升级为 PBKDF2-HMAC-SHA256。旧版无法读取升级后的记录，回滚时需要还原备份。

**Paper** 请单独备份 `plugins/QLoginPaper/`。插件使用该目录下的 `qlogin.db` 和 [config.yml](paper/src/main/resources/config.yml)。默认超时 60 秒，每次连接连续输错 5 次会被踢出。保留 Paper 原有的加盐 SHA-256 数据格式，与模组库不互通。插件包含 bStats 统计组件。

## 上线前复核

在测试服使用普通账号和管理员账号分别验证注册、登录、登出、重连、改密及登录超时。确认登录前无法执行其他命令，登录后命令权限恢复。尤其需要检查代理、其他命令插件及整合包的交互。当前模组以聊天消息提示，旧分支的 ActionBar 倒计时、管理命令参数补全及全部伤害保护没有统一移植。

## 从源码构建

构建机使用 JDK 25、Python 3.10 以上和 curl。Paper 还需要 Maven。将 `JAVA_HOME` 指向 JDK 25 并确保 Maven 使用该 JDK。在仓库根目录执行以下命令。

```shell
python tools/build.py 26.4.1 fabric
python tools/test.py dist/QLogin-1.1.0-fabric-26.4.1.jar
python tools/loader_test.py 26.4.1 fabric
mvn -B -f paper/pom.xml clean package
python paper/check.py
```

模组生成在 `dist/`，Paper 正式包生成在 `paper/target/`。预启动脚本适用于 Fabric 和 Quilt。完整构建和归档方式见 [构建记录](docs/verification.md)。

| 路径 | 内容 |
| --- | --- |
| [versions.json](versions.json) | Minecraft 与加载器目标 |
| [src/main](src/main) | 共享认证、数据库、配置和中英文消息 |
| [src/templates](src/templates) | 按版本生成的连接、命令和 Forge 事件适配器模板 |
| [tools](tools) | 依赖锁定、映射、编译、验证和归档脚本 |
| [tests](tests) | 模组认证回归与预启动检查 |
| [paper](paper) | Paper 插件、Maven 配置和 API 验证 |
| [.github/workflows/build.yml](.github/workflows/build.yml) | GitHub Actions 矩阵构建 |
