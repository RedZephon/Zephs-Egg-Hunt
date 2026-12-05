# Finders Keepers

Seasonal hunts for Paper 26.3. Christmas presents, Easter eggs, Halloween treats and Lunar New
Year envelopes, each run from a calendar so they start and stop on their own. Replaces EggHunt.

- **Hidden presents:** placed with the wand. Every player can open each one once per season. After that, it shows as opened, but only to them.
- **Random presents:** pop up near players. The first player to grab one keeps it.
- **Rewards:** come from one shared pool per theme. Every reward has a rarity, and better present tiers shift the odds towards rarer rewards. Players never see the odds.
- **Leaderboards:** one per season (`christmas-2026`, `easter-2027`), plus all-time stats.
- **Full inventory:** reward items wait in `/hunt claim` instead of dropping on the ground.

## Requirements

- Paper 26.3, Java 25
- Optional:
  - CraftEngine: furniture models and CraftEngine reward items
  - PlaceholderAPI
  - Vault: money rewards (CMI provides it)
  - HeadDatabase: `hdb:` models
  - Floodgate: Bedrock players get chat menus

## Build

```bash
gradle build
```

The jar is `build/libs/FindersKeepers-<version>.jar`. Gradle itself needs to run on Java 21; it
compiles with a Java 25 toolchain.

## Files

```
plugins/FindersKeepers/
  config.yml                 timezone, limits, money fallback, menus, messages
  themes/<theme>/theme.yml   looks, dates, worlds, spawning, messages
  themes/<theme>/rewards.yml rarities, odds per tier, rewards, milestones
  data/placements/<theme>.yml hidden presents (use the wand, not a text editor)
  data/seasons/<season>.yml  progress + leaderboard per season
  data/claims.yml            reward items waiting for /hunt claim
  data/reward-log.csv        every reward handed out
  data/state.yml             manual starts/stops, running hunt
```

The four bundled themes are copied out once. Delete a theme folder and it stays deleted. To add
your own theme, copy a folder and rename it. New settings from plugin updates are added to your
files; your values are never overwritten.

| Theme | Dates | Models | Status |
|---|---|---|---|
| christmas | Dec 1 – Jan 6 | present heads, opened-gift head | ready |
| easter | Palm Sunday – a week after Easter | CraftEngine eggs, claimed egg | ready |
| halloween | Oct 15 – Nov 1 | placeholder heads | template, schedule off |
| lunar-new-year | `windows:` per year | placeholder heads | template, schedule off |

## How rewards work

Opening a present:

1. Picks a rarity using the present tier's row under `odds:`.
2. Picks a reward of that rarity by `weight`.

`rolls:` on the tier decides how many times that happens. Rewards marked `guaranteed: true` come
with every present. Milestones (`every: 10`, `at: [50, 150]`) pay out extra when a player's season
count hits those numbers.

Each reward has one of: `item`, `craftengine`, `stack`, `money`, `xp`, `command`. Add the item in your
hand with `/hunt reward add <theme> <rarity> [weight] [id]`.

To check the odds as an admin:

- `/hunt rewards <theme> <tier>`: exact chances per reward. It also flags rewards that can't be built, such as a missing CraftEngine id.
- `/hunt reward roll <theme> <tier> 1000`: simulates opening presents. Nothing is given.

## Commands

| Command | Who | What |
|---|---|---|
| `/hunt` | everyone | menu (dialog; chat for Bedrock) |
| `/hunt top [season] [page]` | everyone | leaderboard |
| `/hunt stats [player]` | everyone | finds per season |
| `/hunt claim` | everyone | collect rewards that didn't fit |
| `/hunt events` | everyone | calendar |
| `/hunt status`, `/hunt schedule` | admin | what's running, upcoming dates |
| `/hunt start <theme> [3d\|12h\|forever]` | admin | start now (overrides the calendar) |
| `/hunt stop` | admin | stop; a scheduled theme stays off until its window ends |
| `/hunt resume <theme>` | admin | let the calendar run it again |
| `/hunt wand <theme> [tier\|random]` | admin | right-click: hide a present; left-click: remove |
| `/hunt list [theme]`, `/hunt tp <theme> <id>` | admin | find hidden presents |
| `/hunt clear <theme> confirm` | admin | remove every hidden present of a theme |
| `/hunt spawn [tier]` | admin | spawn a random present near you |
| `/hunt rewards`, `/hunt reward add\|roll\|give` | admin | reward tools |
| `/hunt import egghunt [easter-2026]` | admin | import the old EggHunt leaderboard |
| `/hunt reload` | admin | reload config and themes |

Aliases: `/egghunt`, `/fk`.

Permissions:

- `finderskeepers.find` (default: everyone)
- `finderskeepers.admin` (default: op)

## Placeholders

| Placeholder | Value |
|---|---|
| `%finderskeepers_active%` | `true` / `false` |
| `%finderskeepers_theme%`, `_theme_name`, `_season` | running hunt |
| `%finderskeepers_found%` | your finds this season |
| `%finderskeepers_hidden_found%` / `_hidden_total` | hidden presents found / placed |
| `%finderskeepers_rank%` | your rank this season |
| `%finderskeepers_top_<n>_name%`, `_top_<n>_count` | leaderboard |
| `%finderskeepers_lifetime%`, `_lifetime_<theme>` | all-time finds |
| `%finderskeepers_claims%` | rewards waiting |
| `%finderskeepers_ends_in%`, `_next` | time left, next hunt |
| `%finderskeepers_items%`, `_item` | "presents", "present" |

## For other plugins

```java
FindersKeepers.isEventActive();            // any hunt running
FindersKeepers.isEventActive("christmas"); // that theme ("egghunt" means easter)
```

TreasureTrails can call these by reflection after looking the plugin up by name. Bukkit events:
`HuntStartEvent`, `HuntStopEvent`, and `PresentFoundEvent` (cancellable).

## Moving over from EggHunt

1. Remove EggHunt and install Finders Keepers. ProtocolLib and Nexo are no longer needed.
2. Run `/hunt import egghunt easter-2026` to bring the old leaderboard into the Easter 2026 season. Old egg spots are not imported; hide new ones with the wand.
3. Remove any old egg furniture still in the world before Easter.
