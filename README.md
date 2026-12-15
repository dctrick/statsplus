# StatsPlus

StatsPlus is a Paper/Folia plugin that creates animated, in-world 3D player stat boards using display entities.

![StatsPlus board preview](https://raw.githubusercontent.com/dctrick/statsplus/main/image.png)

## Features

- Permanent 3D boards placed in the world
- Player-specific views with live PlaceholderAPI values
- All-time, monthly, weekly, and daily stat tabs
- Animated board reveals and tab transitions
- Configurable colors, items, blocks, layout, refresh rate, and distance
- Automatic board cleanup and respawning
- Folia region scheduler support

## Requirements

- Java 21
- Paper or Folia 1.21.11
- [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) (optional, for placeholder values)

PlaceholderAPI is not required to run the plugin, but placeholders such as `%statistic_player_kills%` will not be resolved unless it is installed.

## Installation

1. Download `StatsPlus-1.0.jar` from the [latest release](https://github.com/dctrick/statsplus/releases/latest).
2. Install a compatible Paper or Folia server.
3. Place `StatsPlus-1.0.jar` in the server's `plugins` directory.
4. Optionally install PlaceholderAPI.
5. Start the server to generate `plugins/StatsPlus/config.yml`.
6. Use `/statsplus reload` after changing the configuration.

## Usage

Players or consoles with `statsplus.admin` can manage boards.

| Command | Description |
| --- | --- |
| `/statsplus place [name]` | Place a board in front of the player |
| `/statsplus remove [name]` | Remove a named board, or the nearest board when used by a player |
| `/statsplus list` | List placed boards and their locations |
| `/statsplus reload` | Reload the plugin configuration |

Board names may contain letters, numbers, underscores, and hyphens, with a maximum length of 32 characters.

When no board name is provided to `/statsplus place`, the plugin generates the next available ID: `board-1`, `board-2`, and so on.

## Configuration

The generated `config.yml` controls board placement, rendering, periods, tiles, styles, and messages.

Key settings include:

```yaml
board:
  distance: 4.5
  view-distance: 24
  scale: 1.0
  refresh-ticks: 20
  look-at-viewer: true
  copy-equipment: false
  animate: true
  spin: true

periods:
  all_time:
    label: ALL TIME
  monthly:
    label: MONTHLY
  weekly:
    label: WEEKLY
  daily:
    label: DAILY

tiles:
  - icon: IRON_SWORD
    label: KILLS
    value: "%statistic_player_kills%"
```

Tiles can use one placeholder for every period or provide separate values:

```yaml
tiles:
  - icon: DIAMOND_SWORD
    label: KILLS
    value:
      default: "%statistic_player_kills%"
      monthly: "%statistic_monthly_player_kills%"
      weekly: "%statistic_weekly_player_kills%"
      daily: "%statistic_daily_player_kills%"
```

The display supports MiniMessage formatting tags in text fields. Invalid materials or values are skipped or replaced with plugin defaults.

Placed board locations are saved separately in `plugins/StatsPlus/boards.yml`.

## Permissions

| Permission | Default | Description |
| --- | --- | --- |
| `statsplus.admin` | Operators | Place, remove, list, and reload boards |

## Building

StatsPlus uses Maven:

```bash
mvn clean package
```

The built plugin JAR is written to `target/StatsPlus-1.0.jar`.
