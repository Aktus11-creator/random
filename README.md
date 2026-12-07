# CoreSMP

Modular all-in-one SMP plugin for **Paper 26.3** (Java 25). GUI-first: each module has one entry command,
everything else is buttons and native Paper dialogs.

**Status:** phase 1 of 6 done: framework (menus, dialogs, SQLite/MySQL storage, messages) and the economy
(wallet, payments, leaderboard, `/eco`, Vault, PlaceholderAPI). See [PLAN.md](PLAN.md) for the roadmap,
commands, permissions and a manual test checklist.

## Download
Prebuilt jar: [`release/CoreSMP-0.1.0-SNAPSHOT.jar`](release/CoreSMP-0.1.0-SNAPSHOT.jar). Put it in `plugins/`
and restart. On first start the server downloads HikariCP and the SQLite/MySQL drivers (needs internet once).

Optional: [Vault](https://www.spigotmc.org/resources/vault.34315/) or VaultUnlocked (CoreSMP becomes the economy
provider) and PlaceholderAPI (`%coresmp_balance%`, `%coresmp_baltop_1_name%`, ...).

## Build
```
./gradlew build        # jar in build/libs/, runs the unit tests
./gradlew runServer    # local Paper 26.3 test server (accept the EULA in run/eula.txt first)
```
Gradle downloads a Java 25 toolchain automatically if you don't have one.

Configuration: `plugins/CoreSMP/config.yml` (module toggles, storage, economy) and `messages.yml` (MiniMessage).
