# QLogin Paper

Bukkit/Paper 登录认证插件，使用 1.12.2 Spigot API 编译，JAR 内含 SQLite JDBC 与 bStats Bukkit 库。

## bStats

插件启用后向 bStats 上报匿名基础统计，使用项目 ID `36386`。服务器管理员可以在 `plugins/bStats/config.yml` 关闭统计。插件停用时 bStats 库会随 Bukkit 插件一起卸载。

## 构建

```powershell
mvn clean package
```

构建产物位于 `target/QLoginPaper.jar`。
