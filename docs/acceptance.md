# QLogin 1.2.2 acceptance notes

[Verification tables](verification.md) · [Upgrade drill](upgrade-1.2.2.md) · [Historical 1.2.1 results](https://github.com/EpochcraftMC/QLogin/blob/1.2.1/docs/acceptance.md) · [Development order](https://github.com/EpochcraftMC/QLogin/issues/10)

These notes describe optional checks. A build with `build_only` set to `true` in `BUILD-INFO.json` skips all of them. Check the run ID and file digest before applying any results. Each row in [server checks](server-checks.csv) represents one host build, client route and walkthrough. An absent combination has no in-world result for that run.

## Vehicle protection (#2)

The [world driver](../tests/loopback/world.py) checks a minecart, boat and horse in six states. The four locked states cover initial registration, logout, reconnect after riding and an operator waiting for TOTP. The two unlocked states cover a registered player and an operator after both factors. A separate held minecart checks logout and disconnect handling.

The [Bukkit fixture](../tests/paper/WorldCheck.java) waits for a tracked entity, requests the mount and compares the passenger list with the player's vehicle. It checks the locked player's position and inventory. The mod fixture records the observation method for each tested game. Older protocols use client passenger samples. Modern versions can also query the server. Host-issued and client-initiated mounts exercise different paths.

## Event conflicts (#3)

[AccessGuard](../paper/src/main/java/epochcraft/cn/qlogin/paper/listener/AccessGuard.java) checks protected actions early and late. It preserves earlier restrictions, rechecks command changes, clears protected completions and denies both uses of an interaction when locked. The guard consumes QLogin commands once and clears the command text on consumption.

[Conflict cases](../tests/paper/ConflictCases.java) cover block breaking and placing, inventory click and drag, pickup and drop, block and entity interaction, chat, command preprocessing, completion and vehicle entry. Each state exercises two event orders. The fixture also attempts a real glass block break on hosts that expose `Player.breakBlock`. See `world_breaks` for that count. Other event dispatch checks cannot establish every possible effect in the world.

The results cover the tested listeners and their order. Other plugins, client implementations and independent logging systems require separate review.

## Private resets (#4)

The [reset suite](../core/src/test/java/epochcraft/cn/qlogin/PasswordResetTest.java) checks target matching, expiry, single use, account changes, reload, preserved factors and both aliases. The [console fixture](../tests/loopback/reset.py) checks hidden terminal input, completion of the request and termination of the old connection. The disposable operator in this step is waiting for TOTP. The fixture also verifies cleanup of temporary request files.

The walkthrough checks the captured console and current plain-text logs for the private input. Translated runs include a separate observation for the local proxy. The rejected argument marker is a fixed, harmless string. Raw logs, player data and private reset files stay on the temporary runner. Before deployment, review [command logging](administration.md#command-logging) and [private reset instructions](administration.md#private-password-reset).

## Offline migration (#5 and #6)

Review the [13 sources](migration-sources.md). Nine SQLite layouts have limited readers. MixAuth and BeaconAuth use dedicated offline exports. HLogin and nLogin are unsupported. Use a fresh preview before each apply. Preserve the source and check identity ownership, permissions and outstanding authentication requirements separately.

[Source compatibility fixtures](../core/src/test/java/epochcraft/cn/qlogin/SourceCompatibilityTest.java) cover original account sign-in, exact identifiers, ambiguous fields, mapped names, incomplete imports and transaction rollback. H2 and SQLite export tests use synthetic data. The [BeaconAuth export fixture](../tests/export_beacon_test.py) checks the world identity mapping in both directions. No production database, online migration or permissions provider is part of this run.

## Timeout recovery (#7)

Both configuration switches start disabled. The [reconnect tests](../core/src/test/java/epochcraft/cn/qlogin/ReconnectWindowTest.java) use a controlled clock and simulated host assertions. They check expiry before login commit and during TOTP, single use, changes in identity, concurrent joins, password changes, lock, logout, reload and restart. The [packaged provider check](../tests/identity/IdentityTest.java) uses stand-ins for Java, Geyser and Floodgate. An enrolled account still needs a fresh code.

Live tests use offline Java identities and loopback addresses. They check that rejoining leaves the player locked. Online-mode handshakes, native Bedrock clients and real Floodgate identity forwarding remain unverified. Leave the feature off where the [identity requirements](integrations.md#one-time-timeout-recovery) have not been established.

## Release and compatibility (#8 and #9)

The [workflow](../.github/workflows/build.yml) checks the shared library on Java 8 and 25, each packaged mod on its target runtime and the plugin across five Java versions. A [stopped data snapshot](../tools/upgrade_test.py) includes the database, key, settings and language files. The original 1.2.1 JAR must reopen the restored snapshot. The separate Modrinth and CurseForge lists contain proposed upload metadata.

The [mail fixture](../tests/mail/local_delivery.py) checks the shared Paper JAR and Forge 1.12.2 JAR on Java 8 and 25. It uses a temporary TLS endpoint on loopback. Implicit TLS and STARTTLS deliver a UTF-8 message. Hostname mismatch and missing STARTTLS are expected failures. No external relay or player mailbox is used.

For [command compatibility](command-design.md), the [account tests](../core/src/test/java/epochcraft/cn/qlogin/FeaturesTest.java) check role and state filtering, old spellings, email challenges, TOTP and password changes. World checks cover the account menu, old and new password and logout commands, both administrator roots, operator permissions and locked states. The client checks the account suggestions as an ordinary player and an operator, then checks the administrator command suggestions as the operator. Check command collisions against the actual server plugin list.

## Reporting

Supply the build URL, JAR filename and digest, game version, Java, loader, client route, role and affected step. Redact identifiers and credentials. Use [private reporting](../SECURITY.md) for authentication or privacy concerns.
