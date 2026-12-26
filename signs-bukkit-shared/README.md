# Aelion Signs

Join/status wall signs for Aelion Cloud. Live fleet data and player Connect go
through **Aelion Aero** (`AeroFleetService`) — this plugin does not hold a panel
token and reads Aero's cached fleet snapshot directly (zero duplicate panel polling).

When no signs are registered (`signs.yml` missing or empty), Aelion Signs runs in
**zero-sign inert mode** (no background tasks scheduled, no empty `signs.yml` written on shutdown)
and activates automatically as soon as the first sign is bound.

## Version bands

One JAR per MC range (same cliffs as Aero).

| Band module | MC range |
|-------------|----------|
| `signs-bukkit-1_8` | 1.8 – 1.12.2 |
| `signs-bukkit-1_13` | 1.13 – 1.16.5 |
| `signs-paper-1_17` | 1.17 – 1.20.6 |
| `signs-paper-1_21` | 1.21.x |
| `signs-paper-26` | 26.1 – 26.x |

Shared logic lives in `signs-bukkit-shared`. Band modules are thin entry points.

## Commands

Aliases: `/aesign`, `/signs`, `/asign`

| Command | Permission | Description |
|---------|------------|-------------|
| `/signs create <group> [filter] [layout=<name>]` | `aelion.signs.admin` | Register the targeted sign for a server group |
| `/signs wizard <group> [layout] [grid\|click]` | `aelion.signs.admin` | Interactive wall setup wizard (corner grid auto-detect or click sequence) |
| `/signs wizard <confirm\|undo\|cancel\|mode\|layout\|status>` | `aelion.signs.admin` | Control active wizard session or undo last bound wall |
| `/signs layout <name\|default>` | `aelion.signs.admin` | Assign a named layout template to the targeted sign |
| `/signs layouts` | `aelion.signs.admin` | List configured layout templates |
| `/signs remove` | `aelion.signs.admin` | Unregister targeted sign |
| `/signs removeall` | `aelion.signs.admin` | Clear all signs |
| `/signs cleanup [world]` | `aelion.signs.admin` | Remove signs in a world |
| `/signs reload` | `aelion.signs.admin` | Reload config + `signs.yml` |
| `/signs debug [group]` | `aelion.signs.admin` | Dump Aero group members, filters, and sign states |

## Config

See shared `config.yml` for:

- **animation** — tick rate, sync mode, proximity gate; per-layout `mode` (`loop` / `pingpong`) with diff-cached rendering
- **forcefield** — shape, radius/height, cooldown, particles, sound (legacy `knockback` key still accepted)
- **layouts & templates** — state-specific frames (`searching`, `starting`, `empty`, `online`, `full`, `ingame`, `offline`, `draining`), named templates (`default`, `compact`, `game-state`, `lobby`), and per-group / per-sign assignment (`layout: <name>`)
- **formatting** — Adventure MiniMessage (`<gradient>`, `<#hex>`, `<bold>`) + legacy `&`/`§` codes on Paper 1.21+/26.x

Placeholders: `%name%`, `%group%`, `%online%`, `%max%`, `%status%`, `%motd%`, `%layout%`.
Placed signs are stored in `signs.yml`.
