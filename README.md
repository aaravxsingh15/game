# Star Dodger

A small arcade game written in **pure Java**: only the standard library (Swing/AWT), no external libraries or build tools.

Fly your ship, collect green energy orbs (+25) and dodge the falling meteors. You have 3 lives, and the game speeds up as your score climbs.

## Run it

Needs Java 11 or newer. From the project folder:

```bash
java src/Game.java
```

Or compile first:

```bash
javac -d out src/Game.java && java -cp out Game
```

## Controls

| Key            | Action           |
|----------------|------------------|
| Arrows / WASD  | Move             |
| Enter          | Start / restart  |
| P              | Pause            |
| Esc            | Quit             |
