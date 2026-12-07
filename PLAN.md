# CoreSMP – plan and progress

Modular all-in-one Paper plugin for **Paper 26.3 / Java 25**, Gradle Kotlin DSL, package `dev.aktus.coresmp`.

Design rule: **GUI-first, minimal commands.** One entry command per module; inventory GUIs for lists,
native Paper dialogs for input/choices/confirmations. Admin commands stay commands.

## Phases

| Phase | Scope | Status |
|---|---|---|
| 1 | Project setup, framework (menus, DialogRouter, DB + migrations, messages, scheduler, player data), Economy + baltop, Vault, PlaceholderAPI (economy placeholders) | **Done – awaiting your test** |
| 2 | Homes + Teleport (TPA/TPAHere/TPAuto, spawn, back, warps, rtp) | Not started |
| 3 | Combat + Settings (+ /msg, /reply, /ignore) | Not started |
| 4 | Shop + Sell (shop.yml single source of prices) | Not started |
| 5 | Auction house (escrow, atomic purchases) | Not started |
| 6 | Polish: placeholders, permissions, config comments, README, /menu hub, extras | Not started |

## Architecture (as built in phase 1)

```
dev.aktus.coresmp
├── CoreSMP / CoreSMPLoader        plugin entry; loader downloads HikariCP + JDBC drivers at start-up
├── core
│   ├── config   CoreConfig        typed config.yml access, money values parsed to cents
│   ├── message  Messages          messages.yml (MiniMessage), auto-adds new keys, safe placeholders
│   ├── scheduler Tasks            main-thread hops, timers, future → main-thread callbacks
│   ├── db       Database, Schema  Hikari pool + ONE ordered DB thread, versioned migrations, SQLite/MySQL
│   ├── player   PlayerDataService load in async pre-login, unload on quit, module load hooks, name lookup
│   ├── menu     Menu, PagedMenu, MenuListener, MenuService, Items, Button
│   ├── dialog   DialogRouter, DialogView, DialogInputSpec, DialogResponse
│   ├── module   Module            enable/disable/reload/registerCommands; toggled in config.yml
│   ├── command  CoreCommand       /coresmp version|reload
│   └── hook     PlaceholderBridge %coresmp_*% (only loaded when PlaceholderAPI is installed)
└── module.economy
    ├── EconomyService             balances & transfers (no Bukkit code, unit tested)
    ├── EconomyRepository          SQL
    ├── BaltopCache, PayFlow, EconomyCommands, EconomyModule
    ├── menu  WalletMenu, BaltopMenu, HistoryMenu
    └── vault VaultBridge, VaultEconomy (only loaded when Vault/VaultUnlocked is installed)
```

### Key decisions
- **Money is `long` cents everywhere.** `Money` is the only place converting to/from text and doubles.
  The database also has `CHECK (balance >= 0)`.
- **One database thread.** All SQL runs in submission order on a single thread. This makes money
  operations deterministic and suits SQLite's single writer.
- **Economy consistency model** (see `EconomyService` javadoc): online accounts live in memory (instant
  Vault answers). Changes mark the account dirty, and a flush writes the absolute value plus the log rows in one
  transaction. Offline accounts use conditional SQL. A transfer that mixes online and offline accounts (paying an
  offline player) is one SQL transaction, so a crash can never apply only half of it.
- **Menus are deny-by-default.** Every click/drag is cancelled. Only whitelisted input slots accept plain
  clicks. Shift-click, number keys, double-click collect, drops and bundles are always blocked. Button actions run
  one tick later and only if the same menu is still open. Click cooldown. Menu items carry a PDC tag and are
  wiped from a player's inventory if one ever escapes. All menus close on disable.
- **Dialogs never trust the client.** Each dialog gets a random token. The button key is
  `coresmp:d/<token>/<button>`. The answer must come from the right player, for their current dialog, within the
  timeout, with an offered button id, and every input value is re-validated server-side (length, control
  chars, ranges/steps, offered option ids). Each dialog can be answered once. Context (who/how much) never
  leaves the server.
- **Optional plugins are isolated** behind bridge classes, so CoreSMP loads fine without Vault/PlaceholderAPI.

## Phase 1 – what exists

### Commands
| Command | Aliases | Permission | Default |
|---|---|---|---|
| `/balance` | `/bal`, `/money`, `/wallet` | `coresmp.economy.balance` | everyone |
| `/balance <player>` | | `coresmp.economy.balance.others` | op |
| `/baltop` | `/balancetop`, `/moneytop` | `coresmp.economy.baltop` | everyone |
| `/eco give\|take\|set <player> <amount>` | `/economy` | `coresmp.economy.admin` | op |
| `/coresmp [version]` | `/csmp` | – | everyone |
| `/coresmp reload` | | `coresmp.command.reload` | op |

Other permissions: `coresmp.economy.pay` (Pay button, default everyone), `coresmp.admin` (all admin perms).

Amounts accept `25`, `2.50`, `1,234.56`, `1.5k`, `2m`, `1b` (max 2 decimals).

### PlaceholderAPI
`%coresmp_balance%`, `%coresmp_balance_plain%`, `%coresmp_balance_compact%`, `%coresmp_baltop_rank%`,
`%coresmp_baltop_<n>_name%`, `%coresmp_baltop_<n>_balance%`, `%coresmp_baltop_<n>_balance_compact%`.

### Tests (`./gradlew test`)
- `MoneyTest`: parsing, formatting, double conversion, percentages.
- `EconomyServiceTest`: online/offline/mixed transfers on a real SQLite file, overdraw, max balance, set,
  load/unload ordering, and a 2,000-operation multi-threaded test (run 5×) that checks money is conserved,
  never negative, and memory == database.
- `DialogValidationTest`: forged dialog answers are rejected.

## Manual test checklist (phase 1)
1. `./gradlew build` → `build/libs/CoreSMP-<version>.jar`. Or `./gradlew runServer` (accept the EULA in
   `run/eula.txt` on first start). The first start downloads HikariCP/SQLite/MySQL drivers into `libraries/`.
2. Console: `coresmp` → lists `economy`. `plugins/CoreSMP/` has `config.yml`, `messages.yml`, `data.db`.
3. Join → `/bal`: wallet shows your head with the starting balance ($100.00).
4. Try to take items out of the wallet: click, shift-click, number keys, double-click, drag. Nothing moves.
5. With a second account online: Pay → pick the player, enter `abc` (error shown in the dialog), `0.001`
   (error), more than you have (error), then `12.5` → confirm dialog → Send. Both get chat messages.
   Pressing Back in the confirm dialog returns with your inputs kept.
6. Wallet → Richest players: paged leaderboard (it refreshes every 60 s; offline players included).
   Wallet → Transaction history: shows the payment.
7. Console: `eco give <name> 1k`, `eco take <name> 5`, `eco set <name> 0`, also for an **offline** player.
   `eco take` more than they have → "not enough money".
8. `baltop` in console prints the top 10. `bal <name>` as op shows another balance.
9. Stop the server, start it again: balances are unchanged.
10. With Vault (or VaultUnlocked) installed: console says "Registered as the Vault economy provider";
    another Vault plugin (e.g. a shop) can charge you. `/vault-info` shows CoreSMP.
11. With PlaceholderAPI: `/papi parse me %coresmp_balance%` and `%coresmp_baltop_1_name%`.
12. Set `modules.economy: false`, restart: `/bal` no longer exists.

## Open questions / notes for later phases
- Module toggles and storage changes need a restart; `/coresmp reload` re-reads everything else.
- MySQL is supported, but sharing one database between several servers at once is **not** (each server
  caches online balances).
- CoreSMP implements the classic Vault `Economy` API, which Vault and VaultUnlocked both serve, so every plugin
  written against classic Vault works. VaultUnlocked's newer `vault2` API is not implemented natively yet. If a
  plugin you use needs it and VaultUnlocked's bridge does not cover it, a native provider can be added in phase 6.
