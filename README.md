# ketto

A 1-on-1 arena PvP plugin for Paper servers.

Two players join a match with `/ketto challenge` or by clicking a join sign. The
plugin backs up their pre-match state, clears their potion effects, applies the
arena kit, teleports them to the arena spawns, and runs rounds until one player
reaches the match's required win count. When the match ends, each player's pre-match state
is restored and players return to where they joined from.

## Features

- Multiple arenas, each with two spawn points and a custom kit
- Join signs protected from destruction while registered, even when their supporting block is removed
- First-to rounds with round countdowns and a scoreboard; challenges can override `required-wins`
- Exact pre-match state restoration with recovery for interrupted matches
- Per-player win/lose stats (`/ketto stats`)
- Messages localized to each player's client locale

## State restoration

At match start, ketto backs up the inventory (including armor, offhand, and
selected hotbar slot), game mode, flight permission/state and fly/walk speeds,
health and absorption, hunger/saturation/exhaustion, XP level/progress/total,
active potion effects, return position, velocity and fall distance, remaining
air, fire/freeze ticks, and stuck arrows/bee stingers.

Leaving the arena restores that state, including after a disconnect, server
restart, or crash. Potion durations keep ticking while the match runs but not
while the server is offline; effects that would have expired are not restored,
and expired absorption effects do not restore their extra hearts. Effects
gained during the match are removed. If the backed-up return position cannot
be applied, ketto falls back to the lobby.

Items on the cursor or crafting grid are preserved as items rather than UI
layout: they are moved into the inventory before backup, with overflow dropped
at the player. ketto does not roll back statistics/advancements, item
cooldowns, custom scoreboards, or state owned by other plugins.

## Requirements

- Paper 1.21.11 or later
- Java 21 or later. Paper 26.x is also tested and requires Java 25.

## Installation

Drop the jar into `plugins/` and restart the server.

## Quick setup

Minimum steps to play your first match:

```
/ketto arena create <arena>
/ketto arena <arena> spawn set 1      # run while standing at spawn 1
/ketto arena <arena> spawn set 2      # run while standing at spawn 2
/ketto arena <arena> enable
```

Two players can then start a match right away: one runs `/ketto challenge <player>`
(the arena name is optional when only one arena is joinable), and the other runs
`/ketto accept` or `/ketto deny`. Add a win count after the arena,
`/ketto challenge <player> <arena> [wins]`, to override `required-wins` for that
match. The challenge message shows the win count and whether the arena has a kit.
Unanswered challenges expire after `challenge-timeout-seconds`.

### Optional setup

```
/ketto arena <arena> kit set          # copies your inventory as the arena kit (default: empty-handed)
/ketto arena <arena> sign set         # while looking at a sign: register a join sign
/ketto lobby set                      # fallback location if a player's pre-match position cannot be restored
```

With a join sign registered, players can also right-click it to join: the first
click waits for an opponent, and a second player starts the countdown. Running
`/ketto arena <arena> enable` or `/ketto arena <arena>` (as an admin) warns about
any unset items.

## Commands

| Command                                 | Permission    | Description                                        |
| --------------------------------------- | ------------- | -------------------------------------------------- |
| `/ketto stats [player]`                 | everyone      | Show your own or another player's stats            |
| `/ketto challenge <player> [arena] [wins]` | everyone   | Challenge a player; arena optional when only one is joinable |
| `/ketto accept` / `/ketto deny`         | everyone      | Answer a pending challenge                         |
| `/ketto cancel`                         | everyone      | Cancel your outgoing pending challenge             |
| `/ketto leave`                          | everyone      | Leave the arena (no penalty before the match starts; counts as a loss mid-match) |
| `/ketto arena <arena>`                  | everyone      | Show arena state, matchup, and (for admins) unset setup items |
| `/ketto lobby set`                      | `ketto.admin` | Save your position as the fallback lobby           |
| `/ketto arena create <arena>`           | `ketto.admin` | Create an arena                                    |
| `/ketto arena <arena> remove`           | `ketto.admin` | Remove an arena (aborts any match)                 |
| `/ketto arena <arena> spawn set <1\|2>` | `ketto.admin` | Save your position as a spawn                      |
| `/ketto arena <arena> kit set`          | `ketto.admin` | Copy your inventory as the arena kit               |
| `/ketto arena <arena> sign set`         | `ketto.admin` | Register the sign you're looking at as a join sign |
| `/ketto arena <arena> sign remove`      | `ketto.admin` | Unregister the arena's join sign                   |
| `/ketto arena <arena> enable\|disable`  | `ketto.admin` | Enable/disable joins (disable aborts a match)      |
| `/ketto recovery list`                  | `ketto.admin` | List pending pre-match state recoveries            |
| `/ketto recovery apply <backupId>`      | `ketto.admin` | Restore a pending backup and teleport the player back (requires the player online and alive) |
| `/ketto recovery discard <backupId>`    | `ketto.admin` | Delete a pending backup, lifting the returning-player restriction |

Admin commands require the `ketto.admin` permission (default: server operators).
`create` is a reserved word and cannot be used as an arena name.
Arena names containing spaces can be used by quoting them, e.g. `/ketto arena "my arena"`.

## Configuration (`config.yml`)

```yaml
player-language: auto
server-language: en
required-wins: 3
challenge-timeout-seconds: 60
```

- `player-language`: `auto` renders chat in each player's client locale; a language code such as `ja` or `en` fixes it server-wide
- `server-language`: language of shared surfaces (signs, scoreboard, console) and the fallback when a player's locale has no translation or a key is missing
- `required-wins`: default rounds needed to win a match
- `challenge-timeout-seconds`: seconds before an unanswered `/ketto challenge` expires

Additional languages can be added as `messages/<lang>.yaml`. The bundled language files are copied there on first startup and then treated as local customizations; plugin updates only append new keys. To pick up corrected bundled wording, merge that key manually or remove the file after backing up any custom edits, then restart the server.

Build instructions and contribution flow live in [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE)
