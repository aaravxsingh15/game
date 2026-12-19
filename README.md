# Java Games

Games written in **pure Java**: only the standard library (Swing/AWT/javax.sound), no external libraries or build tools. Needs Java 11 or newer.

## Frontline Duel (2 players)

A top-down military shooter for two players on one keyboard. First to **15 kills** wins.

```bash
java src/Frontline.java
```

| Player          | Move   | Shoot       | Grenade  | Reload   |
|-----------------|--------|-------------|----------|----------|
| ALPHA (green)   | WASD   | F or Space  | G or Q   | R or E   |
| BRAVO (red)     | Arrows | `/` or Num0 | `.` or Num1 | `,` or Num2 |

Enter starts the match, P pauses and Esc quits.

- You aim in the direction you walk.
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
