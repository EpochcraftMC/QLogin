# Verification scope for 1.2.0

The [support matrix](support-matrix.csv) lists the 179 version-specific mods and one shared Paper JAR. The [workflow](../.github/workflows/build.yml) compiles each mod against its pinned server, mappings and loader, checks the JAR, then runs sign-in, command, event, identity and database tests. The optional provider tests use Geyser and Floodgate test doubles.

Fabric and Quilt checks use a separate pre-launch probe. It loads the server connection and, where applicable, the command dispatcher in the actual loader. The probe confirms that the mixins applied and can load SQLite. It exits before starting a world. The test hook is never distributed.

The Paper check resolves references to 75 Bukkit members against [53 Spigot APIs](paper-api.csv) and exercises the actual shaded JAR. There is no separate 1.16 API in the lockfile. The plugin targets Java 8 bytecode. Run the server with the Java version required by that specific server distribution.

These tests do not simulate a live player handshake or guarantee compatibility with arbitrary proxy, server fork, mod and plugin combinations. Validate account imports on a backup and test sign-in before opening your server.

Historical failures and the retried 1.1.0 matrix are preserved in the [previous release](https://github.com/EpochcraftMC/QLogin/tree/1.1.0/docs).
