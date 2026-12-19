# Java Games

Games written in **pure Java**: only the standard library (Swing/AWT/javax.sound), no external libraries or build tools. Needs Java 11 or newer.

## Frontline Duel (1 or 2 players)

### Download and play (no coding needed)

Get the latest build from the **[Releases page](https://github.com/aaravxsingh15/game/releases/tag/frontline-latest)**:

- **Windows:** `FrontlineDuel-Windows.zip`. Unzip it and double-click `FrontlineDuel.exe`.
- **Mac:** `FrontlineDuel-Mac-AppleSilicon.dmg` (M1 or newer) or `FrontlineDuel-Mac-Intel.dmg`. Drag the app to Applications. The first time, right-click it and choose Open.
- **Anything with Java 17+:** `FrontlineDuel.jar`. Double-click it.

The Windows and Mac apps include Java, so nothing else needs installing. They aren't code-signed, so Windows and macOS warn you the first time you open them. GitHub rebuilds these files automatically (see `.github/workflows/build.yml`) whenever the game code changes.

### Run from source

A top-down military shooter. Play against the computer, or against a friend on the same keyboard. First to **15 kills** wins.

```bash
java src/Frontline.java
```

| Player          | Move   | Shoot       | Grenade  | Reload   |
|-----------------|--------|-------------|----------|----------|
| ALPHA (green)   | WASD   | F or Space  | G or Q   | R or E   |
| BRAVO (red)     | Arrows | `/` or Num0 | `.` or Num1 | `,` or Num2 |

In the menu, use Up/Down to choose a setting and Left/Right to change it: **mode** (1 Player vs CPU or 2 Players), **map** and **difficulty**. Enter starts the match, P pauses and Esc quits. M goes back to the menu from the pause or game-over screen.

### Mouse aiming

With **Alpha Aim: Mouse** (the default against the CPU), Alpha aims at the mouse pointer and can walk in one direction while shooting in another:

| Action  | Input |
|---------|-------|
| Move    | WASD (or arrows when playing solo) |
| Aim     | Mouse |
| Shoot   | Left click (hold) |
| Grenade | Right click |
| Reload  | R |

Mouse aiming starts off in 2-player mode, because the mouse would sit on Bravo's side of the keyboard. You can still turn it on in the menu.

### Playing against the computer

The computer plays as Bravo. You play as Alpha and can use either set of keys above.

| Difficulty | Behaviour |
|------------|-----------|
| Easy       | Slow to react and not very accurate. It only hunts you. |
| Normal     | Grabs weapons and health, throws grenades and runs from yours |
| Hard       | All of Normal, plus fast reactions and sharp aim |

The bot follows the same rules as you: the same speed, ammo and reloads, and it aims by facing the way it moves. It finds its way around walls by searching the map grid.

### Maps

| Map           | Style |
|---------------|-------|
| Outpost       | Open field with scattered cover, a good all-rounder |
| Dust Town     | Desert village with buildings and narrow doorways |
| Frozen River  | A snowfield split by an icy river. Hold the bridges or wade across at half speed. |
| Warehouse     | Tight corridors between storage racks, where the shotgun is strongest |

Every map is mirrored, so both sides are equal. To add your own, copy an entry in the `MAPS` array in `src/Frontline.java` and draw it with characters: `#` wall, `~` water, `1` spawn point, `S`/`M` shotgun/SMG, `H` health, `G` grenades.

- With keyboard aiming, you aim in the direction you walk.
- Everyone spawns with an assault rifle that has unlimited reserve ammo. Pick up a **Shotgun**, **SMG** or **Sniper** (the one in the middle of the map) for a stronger weapon. When its ammo runs out you go back to the rifle.
- Grenades bounce off walls and explode after 1.6 seconds. They can hurt you too.
- Health comes back if you avoid damage for 4 seconds, or grab a health pack straight away.
- You get 2 seconds of spawn protection, which ends as soon as you fire.

## Star Dodger (1 player)

Dodge meteors and collect energy orbs.

```bash
java src/Game.java
```

Arrows/WASD move, Enter starts, P pauses and Esc quits.
