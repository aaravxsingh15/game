import javax.sound.sampled.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/**
 * FRONTLINE DUEL - a 2-player, top-down military shooter in pure Java (Swing/AWT + javax.sound only).
 *
 * Two soldiers on one keyboard. First to 15 kills wins.
 * Pick up weapons, throw grenades, use the walls as cover. Health regenerates when you stay out of fire.
 *
 * Run: java src/Frontline.java
 */
public class Frontline extends JPanel implements ActionListener, KeyListener {

    // ------------------------------------------------------------------ settings
    static final int TILE = 25, COLS = 40, ROWS = 28;
    static final int MAP_W = COLS * TILE, MAP_H = ROWS * TILE;
    static final int HUD_H = 70;
    static final int FPS = 60;
    static final int KILLS_TO_WIN = 15;

    enum State { MENU, PLAYING, PAUSED, OVER }

    enum Difficulty {
        //    label    reaction(ticks) aimError(rad) fireCone(rad) smart(grenades, pickups, dodging)
        EASY  ("Easy",   45, 0.30, 0.20, false),
        NORMAL("Normal", 24, 0.14, 0.12, true),
        HARD  ("Hard",   10, 0.05, 0.08, true);

        final String label; final int reaction; final double aimError, fireCone; final boolean smart;
        Difficulty(String l, int r, double a, double f, boolean s) { label = l; reaction = r; aimError = a; fireCone = f; smart = s; }
    }

    /** What a soldier wants to do this tick, from the keyboard or from the computer. */
    static class Input { double dx, dy, aim = Double.NaN; boolean fire, nade, reload; } // aim: NaN = face where you walk

    // ------------------------------------------------------------------ weapons
    enum Weapon {
        //      name        dmg  pellets spread  speed delay  mag  reserve reload
        RIFLE  ("Assault Rifle", 16, 1, 0.06, 14, 7, 30, -1, 90),
        SMG    ("SMG",           11, 1, 0.12, 13, 4, 40, 120, 70),
        SHOTGUN("Shotgun",       12, 8, 0.30, 12, 45, 6, 18, 110),
        SNIPER ("Sniper",        95, 1, 0.00, 26, 70, 5, 10, 130);

        final String label; final int dmg, pellets, speed, delay, mag, reserve, reload; final double spread;
        Weapon(String l, int d, int p, double s, int sp, int de, int m, int r, int rl) {
            label = l; dmg = d; pellets = p; spread = s; speed = sp; delay = de; mag = m; reserve = r; reload = rl;
        }
    }

    // ------------------------------------------------------------------ entities
    static class Player {
        final int id; String name; final Color color, dark;
        boolean cpu;
        final int up, down, left, right, fire, nade, reload;
        final int altFire, altNade, altReload;
        double x, y, angle, hp;
        Weapon weapon; int mag, reserve, cooldown, reloadTicks, grenades;
        int kills, deaths, respawnTicks, protectTicks, sinceHit, flash;
        boolean alive;

        Player(int id, String name, Color c, int up, int down, int left, int right,
               int fire, int nade, int reload, int altFire, int altNade, int altReload) {
            this.id = id; this.name = name; this.color = c; this.dark = c.darker().darker();
            this.up = up; this.down = down; this.left = left; this.right = right;
            this.fire = fire; this.nade = nade; this.reload = reload;
            this.altFire = altFire; this.altNade = altNade; this.altReload = altReload;
        }

        void giveWeapon(Weapon w) {
            weapon = w; mag = w.mag; reserve = w.reserve; reloadTicks = 0; cooldown = 10;
        }
    }

    static class Bullet {
        double x, y, vx, vy; int dmg, life; Player owner; Weapon weapon;
    }

    static class Grenade {
        double x, y, vx, vy; int fuse; Player owner;
    }

    static class Particle {
        double x, y, vx, vy; int life, max; Color color; double size;
    }

    static class Pickup {
        final double x, y; final char type; int respawn;
        Pickup(double x, double y, char type) { this.x = x; this.y = y; this.type = type; }
    }

    static class FeedLine {
        final String text; final Color color; int life = FPS * 5;
        FeedLine(String t, Color c) { text = t; color = c; }
    }

    // ------------------------------------------------------------------ maps
    // Each map is the left half (20 cols) of the top half (14 rows), mirrored both ways, so it is always fair.
    // #  wall      ~  water (slows you down, bullets fly over it)      1  spawn point
    // S  shotgun   M  SMG   H  health   G  grenades       (a sniper rifle always sits in the centre)
    // Keep pickups out of the last row and last column: those get mirrored right next to themselves.
    record MapDef(String name, String desc, String[] half,
                  Color ground, Color speck, Color wall, Color wallTop, Color wallEdge, Color water) { }

    static final MapDef[] MAPS = {
        new MapDef("OUTPOST", "Open field with scattered cover. A good all-rounder.", new String[]{
            "####################",
            "#1..................",
            "#...................",
            "#..####.......###...",
            "#..#............#...",
            "#..#....S.......#...",
            "#.......####........",
            "#...............H...",
            "#..###.............#",
            "#....#.....##......#",
            "#....#.....##..M....",
            "#1.........G........",
            "#...................",
            "####.....###........",
        }, new Color(58, 62, 48), new Color(64, 68, 53), new Color(120, 112, 95), new Color(140, 132, 112),
           new Color(95, 88, 74), new Color(50, 90, 130)),

        new MapDef("DUST TOWN", "Desert village. Fight through buildings and narrow doorways.", new String[]{
            "####################",
            "#1......#...........",
            "#.......#...........",
            "#...#####...######..",
            "#...........#....#..",
            "#.....S.....#.H..#..",
            "#####.......###.##..",
            "#...................",
            "#..######....###....",
            "#..#....#....#......",
            "#..#.G..........M...",
            "#1.#....#....#......",
            "#..###.##....###....",
            "#...................",
        }, new Color(196, 168, 118), new Color(184, 156, 106), new Color(160, 110, 70), new Color(185, 135, 90),
           new Color(120, 80, 50), new Color(60, 120, 150)),

        new MapDef("FROZEN RIVER", "Snowfield cut by an icy river. Hold the bridges or wade across slowly.", new String[]{
            "####################",
            "#1................~~",
            "#.................~~",
            "#...####........S...",
            "#...#.............~~",
            "#...#....##.......~~",
            "#........##....#..~~",
            "#..............#..~~",
            "#..##.............~~",
            "#..##......H......~~",
            "#1.......#..........",
            "#........#...G....~~",
            "#.....M...........~~",
            "####..............~~",
        }, new Color(225, 232, 240), new Color(205, 215, 228), new Color(110, 120, 135), new Color(150, 160, 175),
           new Color(80, 88, 100), new Color(90, 150, 200)),

        new MapDef("WAREHOUSE", "Tight corridors between storage racks. Shotgun territory.", new String[]{
            "####################",
            "#1..................",
            "#..##.##.##.##.##...",
            "#..##.##.##.##.##...",
            "#...................",
            "#.###.#####.####..S.",
            "#.....#.......#.....",
            "#.H...#..M....#.###.",
            "#.....#.......#.....",
            "#.###.###.#####.###.",
            "#1..................",
            "#..##.##.##.##.##.#.",
            "#..##.##.G#.##.##.#.",
            "#...........#.......",
        }, new Color(70, 72, 76), new Color(78, 80, 84), new Color(150, 95, 45), new Color(180, 120, 60),
           new Color(100, 60, 30), new Color(60, 100, 140)),
    };

    int mapIndex = 0;
    MapDef map = MAPS[0];

    final boolean[][] wall = new boolean[ROWS][COLS];
    final boolean[][] water = new boolean[ROWS][COLS];
    final List<Point2D.Double> spawns1 = new ArrayList<>(), spawns2 = new ArrayList<>();
    final List<Pickup> pickups = new ArrayList<>();

    // ------------------------------------------------------------------ state
    final javax.swing.Timer timer = new javax.swing.Timer(1000 / FPS, this);
    final Random rng = new Random();
    final Set<Integer> held = new HashSet<>();
    final Set<Integer> pressedOnce = new HashSet<>();

    State state = State.MENU;
    boolean cpuMode = true;
    Difficulty difficulty = Difficulty.NORMAL;
    int menuRow = 0; // 0 mode, 1 map, 2 difficulty, 3 aim
    boolean mouseAim = true;           // Alpha aims with the mouse
    double mouseX = MAP_W / 2.0, mouseY = MAP_H / 2.0;
    boolean mouseFire, mouseNade;
    boolean cursorHidden;
    Bot bot;
    Player p1, p2;
    final List<Bullet> bullets = new ArrayList<>();
    final List<Grenade> grenades = new ArrayList<>();
    final List<Particle> particles = new ArrayList<>();
    final List<FeedLine> feed = new ArrayList<>();
    double shake;
    long ticks;
    final Sound sound = new Sound();

    public Frontline() {
        setPreferredSize(new Dimension(MAP_W, MAP_H + HUD_H));
        setBackground(Color.BLACK);
        setFocusable(true);
        addKeyListener(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { mouseX = e.getX(); mouseY = e.getY(); }
            @Override public void mouseDragged(MouseEvent e) { mouseX = e.getX(); mouseY = e.getY(); }
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (SwingUtilities.isLeftMouseButton(e)) mouseFire = true;
                if (SwingUtilities.isRightMouseButton(e)) mouseNade = true;
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) mouseFire = false;
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        setFocusTraversalKeysEnabled(false);
        buildMap();

        p1 = new Player(1, "ALPHA", new Color(90, 200, 120),
                KeyEvent.VK_W, KeyEvent.VK_S, KeyEvent.VK_A, KeyEvent.VK_D,
                KeyEvent.VK_F, KeyEvent.VK_G, KeyEvent.VK_R,
                KeyEvent.VK_SPACE, KeyEvent.VK_Q, KeyEvent.VK_E);
        p2 = new Player(2, "BRAVO", new Color(230, 90, 80),
                KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT,
                KeyEvent.VK_SLASH, KeyEvent.VK_PERIOD, KeyEvent.VK_COMMA,
                KeyEvent.VK_NUMPAD0, KeyEvent.VK_NUMPAD1, KeyEvent.VK_NUMPAD2);
        for (Player p : List.of(p1, p2)) { p.giveWeapon(Weapon.RIFLE); p.hp = 100; p.grenades = 2; }
        bot = new Bot(p2);
        applyMode();
        timer.start();
    }

    void buildMap() {
        map = MAPS[mapIndex];
        spawns1.clear(); spawns2.clear(); pickups.clear();
        for (int r = 0; r < ROWS; r++) {
            Arrays.fill(wall[r], false);
            Arrays.fill(water[r], false);
            String half = map.half()[Math.min(r, ROWS - 1 - r)];
            for (int c = 0; c < COLS; c++) {
                int hc = Math.min(c, COLS - 1 - c);
                char ch = hc < half.length() ? half.charAt(hc) : '.';
                boolean rightSide = c >= COLS / 2;
                double cx = c * TILE + TILE / 2.0, cy = r * TILE + TILE / 2.0;
                switch (ch) {
                    case '#' -> wall[r][c] = true;
                    case '~' -> water[r][c] = true;
                    case '1' -> (rightSide ? spawns2 : spawns1).add(new Point2D.Double(cx, cy));
                    case 'S', 'M', 'N', 'H', 'G' -> pickups.add(new Pickup(cx, cy, ch));
                    default -> { }
                }
            }
        }
        pickups.add(new Pickup(MAP_W / 2.0, MAP_H / 2.0, 'N')); // one sniper rifle in the middle of the map
    }

    void applyMode() {
        p2.cpu = cpuMode;
        p2.name = cpuMode ? "CPU" : "BRAVO";
    }

    void newMatch() {
        applyMode();
        for (Player p : List.of(p1, p2)) {
            p.kills = 0; p.deaths = 0;
            spawn(p);
        }
        bullets.clear(); grenades.clear(); particles.clear(); feed.clear();
        for (Pickup pk : pickups) pk.respawn = 0;
        state = State.PLAYING;
    }

    void spawn(Player p) {
        Player enemy = p == p1 ? p2 : p1;
        List<Point2D.Double> options = p == p1 ? spawns1 : spawns2;
        Point2D.Double best = options.get(0);
        double bestD = -1;
        for (Point2D.Double s : options) {
            double d = enemy.alive ? s.distance(enemy.x, enemy.y) : rng.nextDouble();
            if (d > bestD) { bestD = d; best = s; }
        }
        p.x = best.x; p.y = best.y;
        p.angle = p == p1 ? 0 : Math.PI;
        p.hp = 100; p.alive = true; p.grenades = 2;
        p.protectTicks = FPS * 2; p.sinceHit = 999; p.flash = 0;
        p.giveWeapon(Weapon.RIFLE);
        if (p.cpu) bot.reset();
    }

    // ------------------------------------------------------------------ loop
    @Override
    public void actionPerformed(ActionEvent e) {
        if (state == State.PLAYING) update();
        else updateParticles();
        pressedOnce.clear();
        mouseNade = false;
        updateCursor();
        repaint();
    }

    boolean down(int... codes) { for (int c : codes) if (held.contains(c)) return true; return false; }
    boolean tapped(int... codes) { for (int c : codes) if (pressedOnce.contains(c)) return true; return false; }

    void update() {
        ticks++;
        for (Player p : List.of(p1, p2)) updatePlayer(p);
        updateBullets();
        updateGrenades();
        updatePickups();
        updateParticles();
        feed.removeIf(f -> --f.life <= 0);
        shake *= 0.85;

        if (p1.kills >= KILLS_TO_WIN || p2.kills >= KILLS_TO_WIN) {
            state = State.OVER;
            sound.play("win");
        }
    }

    void updatePlayer(Player p) {
        if (!p.alive) {
            if (--p.respawnTicks <= 0) spawn(p);
            return;
        }
        if (p.protectTicks > 0) p.protectTicks--;
        if (p.flash > 0) p.flash--;

        // Movement: soldier faces the direction they move, unless aiming with the mouse.
        Input in = p.cpu ? bot.think(p == p1 ? p2 : p1) : humanInput(p);
        if (!Double.isNaN(in.aim)) p.angle = in.aim;
        double dx = in.dx, dy = in.dy;
        if (dx != 0 || dy != 0) {
            double len = Math.hypot(dx, dy);
            double speed = p.weapon == Weapon.SNIPER ? 2.2 : p.weapon == Weapon.SMG ? 3.0 : 2.6;
            if (inWater(p.x, p.y)) speed *= 0.5;
            moveWithCollision(p, dx / len * speed, dy / len * speed);
            if (Double.isNaN(in.aim)) p.angle = turnToward(p.angle, Math.atan2(dy, dx), 0.35);
        }

        // Health regeneration after staying out of fire.
        p.sinceHit++;
        if (p.sinceHit > FPS * 4 && p.hp < 100) p.hp = Math.min(100, p.hp + 0.5);

        // Reloading
        if (p.cooldown > 0) p.cooldown--;
        if (p.reloadTicks > 0) {
            if (--p.reloadTicks == 0) {
                int need = p.weapon.mag - p.mag;
                int take = p.reserve < 0 ? need : Math.min(need, p.reserve);
                p.mag += take;
                if (p.reserve >= 0) p.reserve -= take;
            }
        } else if (in.reload && p.mag < p.weapon.mag && p.reserve != 0) {
            startReload(p);
        }

        // Shooting
        if (in.fire && p.cooldown == 0 && p.reloadTicks == 0) {
            if (p.mag > 0) shoot(p);
            else if (p.reserve != 0) startReload(p);
            else { p.giveWeapon(Weapon.RIFLE); addFeed(p.name + " is out of ammo", Color.GRAY); }
        }

        // Grenades
        if (in.nade && p.grenades > 0) {
            p.grenades--;
            Grenade g = new Grenade();
            g.owner = p; g.fuse = (int) (FPS * 1.6);
            g.x = p.x + Math.cos(p.angle) * 14; g.y = p.y + Math.sin(p.angle) * 14;
            g.vx = Math.cos(p.angle) * 7; g.vy = Math.sin(p.angle) * 7;
            grenades.add(g);
            sound.play("throw");
        }
    }

    Input humanInput(Player p) {
        Input in = new Input();
        Player o = cpuMode && p == p1 ? p2 : null; // playing solo: the right-hand keys work too
        if (down(p.up) || o != null && down(o.up)) in.dy -= 1;
        if (down(p.down) || o != null && down(o.down)) in.dy += 1;
        if (down(p.left) || o != null && down(o.left)) in.dx -= 1;
        if (down(p.right) || o != null && down(o.right)) in.dx += 1;
        in.fire = down(p.fire, p.altFire) || o != null && down(o.fire, o.altFire);
        in.nade = tapped(p.nade, p.altNade) || o != null && tapped(o.nade, o.altNade);
        in.reload = tapped(p.reload, p.altReload) || o != null && tapped(o.reload, o.altReload);
        if (p == p1 && mouseAim) {
            in.aim = Math.atan2(mouseY - p.y, mouseX - p.x);
            in.fire |= mouseFire;
            in.nade |= mouseNade;
        }
        return in;
    }

    /** Hide the system pointer while aiming with the mouse in a match; a crosshair is drawn instead. */
    void updateCursor() {
        boolean hide = mouseAim && state == State.PLAYING;
        if (hide == cursorHidden) return;
        cursorHidden = hide;
        setCursor(hide ? Toolkit.getDefaultToolkit().createCustomCursor(
                new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), new Point(), "none")
                : Cursor.getDefaultCursor());
    }

    void drawCrosshair(Graphics2D g) {
        if (!mouseAim || state != State.PLAYING) return;
        int x = (int) mouseX, y = (int) mouseY;
        double spread = p1.alive ? p1.weapon.spread : 0;
        int r = 6 + (int) (spread * 40) + (p1.alive && p1.cooldown > 0 ? 3 : 0);
        g.setStroke(new BasicStroke(3));
        g.setColor(new Color(0, 0, 0, 140));
        drawCross(g, x, y, r);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(p1.alive && p1.reloadTicks > 0 ? Color.ORANGE : p1.color.brighter());
        drawCross(g, x, y, r);
        g.fillOval(x - 1, y - 1, 3, 3);
        g.setStroke(new BasicStroke(1));
    }

    static void drawCross(Graphics2D g, int x, int y, int r) {
        g.drawLine(x - r - 6, y, x - r, y);
        g.drawLine(x + r, y, x + r + 6, y);
        g.drawLine(x, y - r - 6, x, y - r);
        g.drawLine(x, y + r, x, y + r + 6);
    }

    void startReload(Player p) {
        p.reloadTicks = p.weapon.reload;
        sound.play("reload");
    }

    void shoot(Player p) {
        Weapon w = p.weapon;
        p.mag--;
        p.cooldown = w.delay;
        p.protectTicks = 0; // shooting cancels spawn protection
        double mx = p.x + Math.cos(p.angle) * 18, my = p.y + Math.sin(p.angle) * 18;
        double bx = p.x + Math.cos(p.angle) * 8, by = p.y + Math.sin(p.angle) * 8; // start inside the body so point-blank shots hit
        for (int i = 0; i < w.pellets; i++) {
            double a = p.angle + (rng.nextDouble() - 0.5) * 2 * w.spread;
            double spd = w.speed * (w.pellets > 1 ? 0.8 + rng.nextDouble() * 0.4 : 1);
            Bullet b = new Bullet();
            b.x = bx; b.y = by; b.vx = Math.cos(a) * spd; b.vy = Math.sin(a) * spd;
            b.dmg = w.dmg; b.owner = p; b.weapon = w; b.life = w == Weapon.SHOTGUN ? 22 : 120;
            bullets.add(b);
        }
        // muzzle flash
        for (int i = 0; i < 5; i++) {
            spark(mx, my, p.angle + (rng.nextDouble() - 0.5), 2 + rng.nextDouble() * 3, new Color(255, 220, 120), 6, 3);
        }
        if (w == Weapon.SNIPER) shake = Math.max(shake, 4);
        sound.play(w.name());
    }

    void updateBullets() {
        for (Iterator<Bullet> it = bullets.iterator(); it.hasNext(); ) {
            Bullet b = it.next();
            boolean dead = --b.life <= 0;
            int steps = (int) Math.ceil(Math.hypot(b.vx, b.vy) / 4);
            for (int s = 0; s < steps && !dead; s++) {
                b.x += b.vx / steps; b.y += b.vy / steps;
                if (solidAt(b.x, b.y)) {
                    for (int i = 0; i < 4; i++)
                        spark(b.x, b.y, rng.nextDouble() * Math.PI * 2, 1 + rng.nextDouble() * 2, new Color(200, 200, 160), 12, 2);
                    dead = true;
                    break;
                }
                Player target = b.owner == p1 ? p2 : p1;
                if (target.alive && Math.hypot(target.x - b.x, target.y - b.y) < 11) {
                    damage(target, b.dmg, b.owner, b.weapon.label, Math.atan2(b.vy, b.vx));
                    dead = true;
                }
            }
            if (dead) it.remove();
        }
    }

    void updateGrenades() {
        for (Iterator<Grenade> it = grenades.iterator(); it.hasNext(); ) {
            Grenade g = it.next();
            if (!solidAt(g.x + g.vx, g.y)) g.x += g.vx; else g.vx = -g.vx * 0.6;
            if (!solidAt(g.x, g.y + g.vy)) g.y += g.vy; else g.vy = -g.vy * 0.6;
            g.vx *= 0.95; g.vy *= 0.95;
            if (--g.fuse <= 0) {
                explode(g);
                it.remove();
            }
        }
    }

    void explode(Grenade g) {
        double radius = 95;
        shake = 12;
        sound.play("boom");
        for (int i = 0; i < 40; i++) {
            Color c = rng.nextBoolean() ? new Color(255, 160, 40) : new Color(255, 230, 120);
            spark(g.x, g.y, rng.nextDouble() * Math.PI * 2, 1 + rng.nextDouble() * 5, c, 25 + rng.nextInt(15), 4 + rng.nextDouble() * 4);
        }
        for (int i = 0; i < 15; i++)
            spark(g.x, g.y, rng.nextDouble() * Math.PI * 2, 0.5 + rng.nextDouble(), new Color(90, 90, 90), 50, 8);
        for (Player p : List.of(p1, p2)) {
            if (!p.alive) continue;
            double d = Math.hypot(p.x - g.x, p.y - g.y);
            if (d < radius && lineOfSight(g.x, g.y, p.x, p.y)) {
                int dmg = (int) (110 * (1 - d / radius) + 10);
                damage(p, dmg, g.owner, "Grenade", Math.atan2(p.y - g.y, p.x - g.x));
            }
        }
    }

    void damage(Player victim, int dmg, Player attacker, String cause, double dir) {
        if (victim.protectTicks > 0) return;
        victim.hp -= dmg;
        victim.sinceHit = 0;
        victim.flash = 8;
        for (int i = 0; i < 6; i++)
            spark(victim.x, victim.y, dir + (rng.nextDouble() - 0.5), 1 + rng.nextDouble() * 3, new Color(170, 20, 20), 20, 3);
        sound.play("hit");
        if (victim.hp <= 0) {
            victim.alive = false;
            victim.deaths++;
            victim.respawnTicks = FPS * 2;
            for (int i = 0; i < 25; i++)
                spark(victim.x, victim.y, rng.nextDouble() * Math.PI * 2, rng.nextDouble() * 3, new Color(140, 10, 10), 40, 4);
            if (attacker != victim) {
                attacker.kills++;
                addFeed(attacker.name + "  [" + cause + "]  " + victim.name, attacker.color);
            } else {
                addFeed(victim.name + " blew themselves up", Color.ORANGE);
            }
        }
    }

    void updatePickups() {
        for (Pickup pk : pickups) {
            if (pk.respawn > 0) { pk.respawn--; continue; }
            for (Player p : List.of(p1, p2)) {
                if (!p.alive || Math.hypot(p.x - pk.x, p.y - pk.y) > 18) continue;
                boolean taken = true;
                switch (pk.type) {
                    case 'S' -> p.giveWeapon(Weapon.SHOTGUN);
                    case 'M' -> p.giveWeapon(Weapon.SMG);
                    case 'N' -> p.giveWeapon(Weapon.SNIPER);
                    case 'H' -> { if (p.hp >= 100) taken = false; else p.hp = 100; }
                    case 'G' -> { if (p.grenades >= 4) taken = false; else p.grenades = Math.min(4, p.grenades + 2); }
                    default -> taken = false;
                }
                if (taken) {
                    pk.respawn = FPS * 12;
                    sound.play("pickup");
                    break;
                }
            }
        }
    }

    void updateParticles() {
        for (Iterator<Particle> it = particles.iterator(); it.hasNext(); ) {
            Particle pt = it.next();
            pt.x += pt.vx; pt.y += pt.vy; pt.vx *= 0.92; pt.vy *= 0.92;
            if (--pt.life <= 0) it.remove();
        }
    }

    // ------------------------------------------------------------------ helpers
    void moveWithCollision(Player p, double dx, double dy) {
        double r = 10;
        if (!circleHitsWall(p.x + dx, p.y, r)) p.x += dx;
        if (!circleHitsWall(p.x, p.y + dy, r)) p.y += dy;
    }

    boolean circleHitsWall(double x, double y, double r) {
        int c0 = (int) ((x - r) / TILE), c1 = (int) ((x + r) / TILE);
        int r0 = (int) ((y - r) / TILE), r1 = (int) ((y + r) / TILE);
        for (int row = r0; row <= r1; row++)
            for (int col = c0; col <= c1; col++) {
                if (row < 0 || col < 0 || row >= ROWS || col >= COLS) return true;
                if (!wall[row][col]) continue;
                double nx = Math.max(col * TILE, Math.min(x, col * TILE + TILE));
                double ny = Math.max(row * TILE, Math.min(y, row * TILE + TILE));
                if ((x - nx) * (x - nx) + (y - ny) * (y - ny) < r * r) return true;
            }
        return false;
    }

    boolean inWater(double x, double y) {
        int c = (int) (x / TILE), r = (int) (y / TILE);
        return r >= 0 && c >= 0 && r < ROWS && c < COLS && water[r][c];
    }

    boolean solidAt(double x, double y) {
        int c = (int) Math.floor(x / TILE), r = (int) Math.floor(y / TILE);
        return r < 0 || c < 0 || r >= ROWS || c >= COLS || wall[r][c];
    }

    boolean lineOfSight(double x0, double y0, double x1, double y1) {
        double d = Math.hypot(x1 - x0, y1 - y0);
        int steps = (int) (d / 5) + 1;
        for (int i = 1; i < steps; i++) {
            double t = i / (double) steps;
            if (solidAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)) return false;
        }
        return true;
    }

    static double turnToward(double a, double target, double rate) {
        double diff = Math.atan2(Math.sin(target - a), Math.cos(target - a));
        if (Math.abs(diff) < rate) return target;
        return a + Math.signum(diff) * rate;
    }

    void spark(double x, double y, double angle, double speed, Color c, int life, double size) {
        Particle p = new Particle();
        p.x = x; p.y = y; p.vx = Math.cos(angle) * speed; p.vy = Math.sin(angle) * speed;
        p.life = p.max = life; p.color = c; p.size = size;
        particles.add(p);
    }

    void addFeed(String text, Color c) {
        feed.add(0, new FeedLine(text, c));
        if (feed.size() > 5) feed.remove(feed.size() - 1);
    }

    // ------------------------------------------------------------------ drawing
    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        AffineTransform base = g.getTransform();
        if (shake > 0.5) g.translate((rng.nextDouble() - 0.5) * shake, (rng.nextDouble() - 0.5) * shake);

        drawMap(g);
        drawPickups(g);
        for (Grenade gr : grenades) drawGrenade(gr, g);
        for (Bullet b : bullets) {
            g.setColor(b.weapon == Weapon.SNIPER ? new Color(255, 255, 255) : new Color(255, 230, 140));
            g.setStroke(new BasicStroke(b.weapon == Weapon.SNIPER ? 3 : 2));
            g.draw(new Line2D.Double(b.x, b.y, b.x - b.vx * 0.8, b.y - b.vy * 0.8));
        }
        for (Particle pt : particles) {
            float a = Math.max(0, Math.min(1, pt.life / (float) pt.max));
            g.setColor(new Color(pt.color.getRed(), pt.color.getGreen(), pt.color.getBlue(), (int) (a * 255)));
            double s = pt.size;
            g.fill(new Ellipse2D.Double(pt.x - s / 2, pt.y - s / 2, s, s));
        }
        if (state != State.MENU) for (Player p : List.of(p1, p2)) drawPlayer(p, g);

        g.setTransform(base);
        drawHud(g);
        drawCrosshair(g);

        if (state == State.MENU) drawMenu(g);
        else if (state == State.PAUSED) overlay(g, "PAUSED", "P resume   -   M quit to menu", Color.YELLOW);
        else if (state == State.OVER) {
            Player w = p1.kills >= KILLS_TO_WIN ? p1 : p2;
            String title = cpuMode ? (w == p1 ? "VICTORY" : "DEFEATED") : w.name + " WINS";
            overlay(g, title, p1.kills + " - " + p2.kills + "      ENTER rematch   -   M change map", w.color);
        }
    }

    void drawMap(Graphics2D g) {
        g.setColor(map.ground());
        g.fillRect(0, 0, MAP_W, MAP_H);
        // ground texture
        g.setColor(map.speck());
        for (int r = 0; r < ROWS; r++)
            for (int c = 0; c < COLS; c++)
                if (((r * 7 + c * 13) % 5) == 0) g.fillRect(c * TILE + 6, r * TILE + 9, 3, 3);
        // water with moving ripples
        for (int r = 0; r < ROWS; r++)
            for (int c = 0; c < COLS; c++) {
                if (!water[r][c]) continue;
                int x = c * TILE, y = r * TILE;
                g.setColor(map.water());
                g.fillRect(x, y, TILE, TILE);
                g.setColor(map.water().brighter());
                int off = (int) ((ticks / 3 + r * 5) % TILE);
                g.drawLine(x + off, y + 8, Math.min(x + TILE - 1, x + off + 8), y + 8);
                g.drawLine(x + (off + 12) % TILE, y + 18, Math.min(x + TILE - 1, x + (off + 12) % TILE + 6), y + 18);
            }
        for (int r = 0; r < ROWS; r++)
            for (int c = 0; c < COLS; c++) {
                if (!wall[r][c]) continue;
                int x = c * TILE, y = r * TILE;
                g.setColor(new Color(30, 30, 26));
                g.fillRect(x + 3, y + 3, TILE, TILE);           // shadow
                g.setColor(map.wall());
                g.fillRect(x, y, TILE, TILE);
                g.setColor(map.wallTop());
                g.fillRect(x, y, TILE, 4);
                g.setColor(map.wallEdge());
                g.drawRect(x, y, TILE - 1, TILE - 1);
            }
    }

    void drawPickups(Graphics2D g) {
        for (Pickup pk : pickups) {
            if (pk.respawn > 0) continue;
            double bob = Math.sin((ticks + pk.x) * 0.08) * 2;
            int x = (int) pk.x, y = (int) (pk.y + bob);
            g.setColor(new Color(0, 0, 0, 90));
            g.fillOval(x - 10, (int) pk.y + 6, 20, 6);
            switch (pk.type) {
                case 'H' -> {
                    g.setColor(Color.WHITE); g.fillRoundRect(x - 9, y - 9, 18, 18, 5, 5);
                    g.setColor(new Color(210, 30, 30)); g.fillRect(x - 2, y - 7, 4, 14); g.fillRect(x - 7, y - 2, 14, 4);
                }
                case 'G' -> {
                    g.setColor(new Color(60, 90, 50)); g.fillOval(x - 7, y - 6, 14, 14);
                    g.setColor(new Color(200, 200, 200)); g.fillRect(x - 2, y - 10, 4, 5);
                    label(g, "x2", x, y + 20);
                }
                default -> {
                    g.setColor(new Color(40, 40, 40)); g.fillRoundRect(x - 12, y - 5, 24, 10, 4, 4);
                    g.setColor(new Color(240, 200, 60)); g.drawRoundRect(x - 12, y - 5, 24, 10, 4, 4);
                    String n = pk.type == 'S' ? "SHOTGUN" : pk.type == 'M' ? "SMG" : "SNIPER";
                    label(g, n, x, y + 18);
                }
            }
        }
    }

    void drawGrenade(Grenade gr, Graphics2D g) {
        boolean blink = gr.fuse < FPS / 2 && (gr.fuse / 4) % 2 == 0;
        g.setColor(blink ? Color.RED : new Color(50, 80, 45));
        g.fill(new Ellipse2D.Double(gr.x - 5, gr.y - 5, 10, 10));
        g.setColor(Color.BLACK);
        g.draw(new Ellipse2D.Double(gr.x - 5, gr.y - 5, 10, 10));
    }

    void drawPlayer(Player p, Graphics2D g) {
        if (!p.alive) {
            g.setColor(new Color(100, 10, 10, 150));
            g.fillOval((int) p.x - 12, (int) p.y - 8, 24, 16);
            label(g, "respawn " + (p.respawnTicks / FPS + 1), (int) p.x, (int) p.y - 16);
            return;
        }
        if (p.protectTicks > 0 && (ticks / 4) % 2 == 0) return;

        AffineTransform old = g.getTransform();
        g.translate(p.x, p.y);

        g.setColor(new Color(0, 0, 0, 80));
        g.fillOval(-11, -8, 26, 22);

        g.rotate(p.angle);
        // gun
        int gunLen = p.weapon == Weapon.SNIPER ? 26 : p.weapon == Weapon.SHOTGUN ? 20 : p.weapon == Weapon.SMG ? 15 : 21;
        g.setColor(new Color(30, 30, 30));
        g.fillRect(4, 2, gunLen, 5);
        // shoulders / body
        g.setColor(p.flash > 0 ? Color.WHITE : p.color);
        g.fill(new Ellipse2D.Double(-9, -12, 18, 24));
        g.setColor(p.dark);
        g.draw(new Ellipse2D.Double(-9, -12, 18, 24));
        // helmet
        g.setColor(p.dark);
        g.fill(new Ellipse2D.Double(-7, -7, 14, 14));
        g.setColor(p.color.darker());
        g.fill(new Ellipse2D.Double(-5, -5, 9, 9));
        g.setTransform(old);

        // overhead health bar + name
        int w = 30;
        g.setColor(new Color(0, 0, 0, 160));
        g.fillRect((int) p.x - w / 2, (int) p.y - 22, w, 4);
        g.setColor(p.hp > 50 ? new Color(90, 220, 90) : p.hp > 25 ? Color.ORANGE : Color.RED);
        g.fillRect((int) p.x - w / 2, (int) p.y - 22, (int) (w * Math.max(0, p.hp) / 100), 4);
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(p.color);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(p.name, (int) p.x - fm.stringWidth(p.name) / 2, (int) p.y - 26);
        if (p.reloadTicks > 0) label(g, "RELOADING", (int) p.x, (int) p.y + 26);
    }

    void label(Graphics2D g, String s, int cx, int y) {
        g.setFont(new Font("SansSerif", Font.BOLD, 9));
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(s);
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRoundRect(cx - w / 2 - 3, y - 9, w + 6, 12, 4, 4);
        g.setColor(Color.WHITE);
        g.drawString(s, cx - fm.stringWidth(s) / 2, y);
    }

    void drawHud(Graphics2D g) {
        // top scoreboard
        String score = p1.kills + "  -  " + p2.kills;
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(MAP_W / 2 - 110, 4, 220, 30, 10, 10);
        g.setFont(new Font("SansSerif", Font.BOLD, 18));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(p1.color); g.drawString(p1.name, MAP_W / 2 - 100, 25);
        g.setColor(Color.WHITE); g.drawString(score, MAP_W / 2 - fm.stringWidth(score) / 2, 25);
        g.setColor(p2.color); g.drawString(p2.name, MAP_W / 2 + 100 - fm.stringWidth(p2.name), 25);

        // kill feed
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        fm = g.getFontMetrics();
        int fy = 54;
        for (FeedLine f : feed) {
            int w = fm.stringWidth(f.text);
            g.setColor(new Color(0, 0, 0, 140));
            g.fillRect(MAP_W - w - 22, fy - 14, w + 12, 19);
            g.setColor(f.color);
            g.drawString(f.text, MAP_W - w - 16, fy);
            fy += 22;
        }

        // bottom panel
        g.setColor(new Color(20, 22, 18));
        g.fillRect(0, MAP_H, MAP_W, HUD_H);
        drawPlayerPanel(g, p1, 15);
        drawPlayerPanel(g, p2, MAP_W / 2 + 15);
        g.setColor(new Color(60, 60, 55));
        g.fillRect(MAP_W / 2 - 1, MAP_H + 8, 2, HUD_H - 16);
    }

    void drawPlayerPanel(Graphics2D g, Player p, int x) {
        int y = MAP_H + 10;
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.setColor(p.color);
        g.drawString(p.name, x, y + 14);
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.setColor(Color.LIGHT_GRAY);
        g.drawString("K " + p.kills + "  D " + p.deaths, x, y + 32);

        // health bar
        int bx = x + 90, bw = 160;
        g.setColor(new Color(50, 50, 50));
        g.fillRect(bx, y + 2, bw, 14);
        g.setColor(p.hp > 50 ? new Color(90, 200, 90) : p.hp > 25 ? Color.ORANGE : Color.RED);
        g.fillRect(bx, y + 2, (int) (bw * Math.max(0, p.hp) / 100), 14);
        g.setColor(Color.WHITE);
        g.drawRect(bx, y + 2, bw, 14);
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.drawString((int) Math.max(0, p.hp) + " HP", bx + 4, y + 13);

        // weapon + ammo
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        g.setColor(new Color(240, 200, 60));
        g.drawString(p.weapon.label, bx, y + 36);
        String ammo = p.reloadTicks > 0 ? "reloading..." : p.mag + " / " + (p.reserve < 0 ? "\u221E" : p.reserve);
        g.setColor(Color.WHITE);
        g.drawString(ammo, bx + 115, y + 36);

        // grenades
        g.drawString("Grenades:", bx + 190, y + 14);
        for (int i = 0; i < p.grenades; i++) {
            g.setColor(new Color(90, 130, 80));
            g.fillOval(bx + 262 + i * 14, y + 3, 11, 11);
        }
        g.setFont(new Font("SansSerif", Font.PLAIN, 10));
        g.setColor(Color.GRAY);
        String keys = p.cpu ? "Computer opponent  (" + difficulty.label + ")"
                : p == p1 && mouseAim ? (cpuMode ? "WASD/Arrows" : "WASD") + " move  Mouse aim  Left click shoot  Right click grenade  R reload"
                : p == p1 && cpuMode ? "WASD/Arrows move  F/Space/'/' shoot  G/Q/. grenade  R/E/, reload"
                : p == p1 ? "WASD move  F/Space shoot  G/Q grenade  R/E reload"
                : "Arrows move  / shoot  . grenade  , reload";
        g.drawString(keys, x, y + 52);
    }

    void overlay(Graphics2D g, String title, String sub, Color c) {
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRect(0, 0, MAP_W, MAP_H + HUD_H);
        centered(g, title, 56, c, MAP_H / 2 - 10);
        centered(g, sub, 20, Color.WHITE, MAP_H / 2 + 30);
    }

    void drawMenu(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 185));
        g.fillRect(0, 0, MAP_W, MAP_H + HUD_H);
        centered(g, "FRONTLINE DUEL", 64, new Color(240, 200, 60), 120);
        centered(g, "Top-down shooter   -   vs the computer or 2 players   -   first to " + KILLS_TO_WIN + " kills wins", 18, Color.LIGHT_GRAY, 155);

        // settings
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(MAP_W / 2 - 320, 172, 640, 185, 16, 16);
        String[] labels = {"MODE", "MAP", "DIFFICULTY", "ALPHA AIM"};
        String[] values = {cpuMode ? "1 PLAYER  vs  CPU" : "2 PLAYERS", map.name(), cpuMode ? difficulty.label : "-",
                           mouseAim ? "Mouse" : "Keyboard"};
        for (int i = 0; i < 4; i++) {
            int ry = 207 + i * 42;
            boolean sel = i == menuRow, off = i == 2 && !cpuMode;
            Color c = off ? new Color(90, 90, 90) : sel ? new Color(240, 200, 60) : Color.WHITE;
            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            g.setColor(sel ? c : Color.GRAY);
            g.drawString(labels[i], MAP_W / 2 - 290, ry);
            String v = sel && !off ? "<   " + values[i] + "   >" : values[i];
            g.setFont(new Font("SansSerif", Font.BOLD, 24));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(c);
            g.drawString(v, MAP_W / 2 + 60 - fm.stringWidth(v) / 2, ry + 2);
        }
        centered(g, map.desc(), 14, Color.LIGHT_GRAY, 380);

        int y = 425;
        if (cpuMode) {
            centered(g, "YOU  -  ALPHA", 22, p1.color, y);
            centered(g, mouseAim ? "WASD or ARROWS move   -   MOUSE aim   -   LEFT CLICK shoot   -   RIGHT CLICK grenade   -   R reload"
                                 : "WASD or ARROWS move   -   F / SPACE / '/' shoot   -   G / Q / . grenade   -   R / E / , reload", 15, Color.WHITE, y + 26);
            centered(g, "CPU  -  BRAVO  (" + difficulty.label + ")", 22, p2.color, y + 76);
            centered(g, difficulty == Difficulty.EASY ? "Slow to react and not very accurate. Good for learning."
                      : difficulty == Difficulty.NORMAL ? "Hunts you, grabs weapons and health, throws grenades."
                      : "Fast reactions, sharp aim, and it knows how to use grenades.", 15, Color.WHITE, y + 102);
        } else {
            centered(g, "ALPHA (left)", 22, p1.color, y);
            centered(g, mouseAim ? "WASD move   -   MOUSE aim   -   LEFT CLICK shoot   -   RIGHT CLICK grenade   -   R reload"
                                 : "WASD move   -   F or SPACE shoot   -   G or Q grenade   -   R or E reload", 16, Color.WHITE, y + 26);
            centered(g, "BRAVO (right)", 22, p2.color, y + 76);
            centered(g, "ARROWS move   -   /  shoot   -   .  grenade   -   ,  reload   (or Numpad 0 / 1 / 2)", 16, Color.WHITE, y + 102);
        }

        centered(g, (mouseAim ? "Alpha aims with the mouse; keyboard aiming points where you walk. "
                              : "You aim where you walk. ") + "Grab weapons, health and grenades.", 15, Color.LIGHT_GRAY, y + 150);
        centered(g, "Stay out of fire for 4 seconds to regenerate health. Water slows you down.", 15, Color.LIGHT_GRAY, y + 172);

        if ((System.currentTimeMillis() / 500) % 2 == 0)
            centered(g, "Press ENTER to deploy", 26, Color.WHITE, y + 225);
        centered(g, "UP / DOWN choose   -   LEFT / RIGHT change   -   P pause   -   M menu   -   ESC quit", 14, Color.GRAY, y + 255);
    }

    void centered(Graphics2D g, String s, int size, Color c, int y) {
        g.setFont(new Font("SansSerif", Font.BOLD, size));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(c);
        g.drawString(s, (MAP_W - fm.stringWidth(s)) / 2, y);
    }

    // ------------------------------------------------------------------ input
    @Override
    public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        if (held.add(k)) pressedOnce.add(k);

        if (k == KeyEvent.VK_ENTER && (state == State.MENU || state == State.OVER)) newMatch();
        else if (k == KeyEvent.VK_P && state == State.PLAYING) state = State.PAUSED;
        else if (k == KeyEvent.VK_P && state == State.PAUSED) state = State.PLAYING;
        else if (k == KeyEvent.VK_M && (state == State.PAUSED || state == State.OVER)) {
            state = State.MENU;
            bullets.clear(); grenades.clear(); particles.clear(); feed.clear();
        } else if (state == State.MENU && (k == KeyEvent.VK_LEFT || k == KeyEvent.VK_A)) changeSetting(-1);
        else if (state == State.MENU && (k == KeyEvent.VK_RIGHT || k == KeyEvent.VK_D)) changeSetting(1);
        else if (state == State.MENU && (k == KeyEvent.VK_UP || k == KeyEvent.VK_W)) moveMenu(-1);
        else if (state == State.MENU && (k == KeyEvent.VK_DOWN || k == KeyEvent.VK_S)) moveMenu(1);
        else if (k == KeyEvent.VK_ESCAPE) System.exit(0);
    }

    void moveMenu(int dir) {
        int[] rows = cpuMode ? new int[]{0, 1, 2, 3} : new int[]{0, 1, 3};
        int idx = 0;
        for (int i = 0; i < rows.length; i++) if (rows[i] == menuRow) idx = i;
        menuRow = rows[(idx + dir + rows.length) % rows.length];
        sound.play("reload");
    }

    void changeSetting(int dir) {
        if (menuRow == 0) {
            cpuMode = !cpuMode;
            mouseAim = cpuMode; // solo: mouse by default. 2 players: the mouse would sit on Bravo's keys
            applyMode();
            sound.play("pickup");
        }
        else if (menuRow == 1) changeMap(dir);
        else if (menuRow == 3) { mouseAim = !mouseAim; sound.play("pickup"); }
        else {
            Difficulty[] all = Difficulty.values();
            difficulty = all[(difficulty.ordinal() + dir + all.length) % all.length];
            sound.play("pickup");
        }
    }

    void changeMap(int dir) {
        mapIndex = (mapIndex + dir + MAPS.length) % MAPS.length;
        buildMap();
        sound.play("pickup");
    }

    @Override public void keyReleased(KeyEvent e) { held.remove(e.getKeyCode()); }
    @Override public void keyTyped(KeyEvent e) { }

    // ------------------------------------------------------------------ computer opponent
    /**
     * Drives a soldier with the same Input a human produces, so it obeys the same rules
     * (speed, facing, ammo, reloads). It finds its way around walls with a breadth-first search on the tile grid.
     */
    class Bot {
        final Player me;
        int seenTicks, repathTicks, stuckTicks, unstickTicks, nadeCooldown, aimTicks, lostTicks = 999;
        double aimOffset, lastX, lastY, unstickAngle, lastSeenX, lastSeenY;
        List<int[]> path = new ArrayList<>();
        int goalR = -1, goalC = -1;

        Bot(Player me) { this.me = me; }

        void reset() {
            path.clear(); seenTicks = 0; stuckTicks = 0; unstickTicks = 0;
            nadeCooldown = FPS * 3; lastX = me.x; lastY = me.y; lostTicks = 999;
        }

        Input think(Player enemy) {
            Difficulty d = difficulty;
            Input in = new Input();
            if (nadeCooldown > 0) nadeCooldown--;
            if (--aimTicks <= 0) { aimOffset = (rng.nextDouble() * 2 - 1) * d.aimError; aimTicks = 30; }

            boolean see = enemy.alive && lineOfSight(me.x, me.y, enemy.x, enemy.y);
            seenTicks = see ? seenTicks + 1 : 0;
            if (see) { lostTicks = 0; lastSeenX = enemy.x; lastSeenY = enemy.y; } else lostTicks++;
            double dist = Math.hypot(enemy.x - me.x, enemy.y - me.y);
            Grenade danger = d.smart ? nearestGrenade(120) : null;

            if (danger != null) {
                // run from a grenade that is about to go off
                steer(in, Math.atan2(me.y - danger.y, me.x - danger.x));
            } else if (see) {
                double toEnemy = Math.atan2(enemy.y - me.y, enemy.x - me.x);
                double range = me.weapon == Weapon.SHOTGUN ? 170 : me.weapon == Weapon.SMG ? 400 : 2000;
                double keep = me.weapon == Weapon.SHOTGUN ? 90 : me.weapon == Weapon.SMG ? 150
                            : me.weapon == Weapon.SNIPER ? 320 : 220;
                double aim = toEnemy + aimOffset;
                double aimErr = Math.abs(Math.atan2(Math.sin(aim - me.angle), Math.cos(aim - me.angle)));
                // Facing follows movement, so: close in while far away; once in range, tap toward
                // the enemy to turn and then hold still to shoot (same thing a human player does).
                if (dist > keep && !clearPath(enemy)) moveTo(in, enemy.x, enemy.y); // walk around the corner
                else if (dist > keep || aimErr > 0.05) steer(in, aim);
                double off = Math.abs(Math.atan2(Math.sin(toEnemy - me.angle), Math.cos(toEnemy - me.angle)));
                double cone = d.fireCone + (me.weapon == Weapon.SHOTGUN ? 0.15 : 0);
                if (seenTicks >= d.reaction && off < cone && dist < range * 1.2) in.fire = true;
                if (d.smart && nadeCooldown == 0 && me.grenades > 0 && dist > 110 && dist < 230
                        && off < 0.3 && rng.nextDouble() < 0.03) {
                    in.nade = true;
                    nadeCooldown = FPS * 6;
                }
            } else if (enemy.alive && lostTicks < 45) {
                // just lost sight of the enemy: chase where they were last seen instead of changing plans
                moveTo(in, lastSeenX, lastSeenY);
            } else {
                if (me.reloadTicks == 0 && me.reserve != 0 && me.mag < me.weapon.mag / 2) in.reload = true;
                double[] goal = chooseGoal(enemy);
                moveTo(in, goal[0], goal[1]);
            }

            // get unstuck if walking into a wall
            double moved = Math.hypot(me.x - lastX, me.y - lastY);
            lastX = me.x; lastY = me.y;
            if ((in.dx != 0 || in.dy != 0) && moved < 0.3) stuckTicks++; else stuckTicks = 0;
            if (stuckTicks > 15) {
                unstickTicks = 20; unstickAngle = rng.nextDouble() * Math.PI * 2;
                stuckTicks = 0; path.clear();
            }
            if (unstickTicks > 0) { unstickTicks--; steer(in, unstickAngle); }
            return in;
        }

        double[] chooseGoal(Player enemy) {
            Difficulty d = difficulty;
            if (d.smart) {
                Pickup want = null;
                if (me.hp < 50) want = nearestPickup("H", 9999);
                if (want == null && me.weapon == Weapon.RIFLE) want = nearestPickup("SMN", 320);
                if (want == null && me.grenades == 0) want = nearestPickup("G", 260);
                if (want != null) return new double[]{want.x, want.y};
            }
            if (enemy.alive) return new double[]{enemy.x, enemy.y};
            return new double[]{MAP_W / 2.0, MAP_H / 2.0};
        }

        /** True if the bot's whole body (not just its centre) can walk straight to the target. */
        boolean clearPath(Player t) {
            double a = Math.atan2(t.y - me.y, t.x - me.x), ox = -Math.sin(a) * 9, oy = Math.cos(a) * 9;
            return lineOfSight(me.x + ox, me.y + oy, t.x + ox, t.y + oy) && lineOfSight(me.x - ox, me.y - oy, t.x - ox, t.y - oy);
        }

        Pickup nearestPickup(String types, double maxDist) {
            Pickup best = null;
            double bestD = maxDist;
            for (Pickup pk : pickups) {
                if (pk.respawn > 0 || types.indexOf(pk.type) < 0) continue;
                double dd = Math.hypot(pk.x - me.x, pk.y - me.y);
                if (dd < bestD) { bestD = dd; best = pk; }
            }
            return best;
        }

        Grenade nearestGrenade(double radius) {
            for (Grenade g : grenades)
                if (Math.hypot(g.x - me.x, g.y - me.y) < radius) return g;
            return null;
        }

        void steer(Input in, double angle) { in.dx = Math.cos(angle); in.dy = Math.sin(angle); }

        void moveTo(Input in, double tx, double ty) {
            int tr = (int) (ty / TILE), tc = (int) (tx / TILE);
            if (--repathTicks <= 0 || tr != goalR || tc != goalC || path.isEmpty()) {
                path = findPath((int) (me.y / TILE), (int) (me.x / TILE), tr, tc);
                goalR = tr; goalC = tc; repathTicks = 20;
            }
            while (!path.isEmpty()) {
                int[] n = path.get(0);
                if (Math.hypot(n[1] * TILE + TILE / 2.0 - me.x, n[0] * TILE + TILE / 2.0 - me.y) < 8) path.remove(0);
                else break;
            }
            if (path.isEmpty()) { steer(in, Math.atan2(ty - me.y, tx - me.x)); return; }
            int[] n = path.get(0);
            steer(in, Math.atan2(n[0] * TILE + TILE / 2.0 - me.y, n[1] * TILE + TILE / 2.0 - me.x));
        }

        /** Breadth-first search over open tiles; returns the tiles to walk through (start excluded). */
        List<int[]> findPath(int sr, int sc, int tr, int tc) {
            List<int[]> out = new ArrayList<>();
            if (sr == tr && sc == tc) return out;
            int[] prev = new int[ROWS * COLS];
            Arrays.fill(prev, -1);
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            int start = sr * COLS + sc, target = tr * COLS + tc;
            prev[start] = start;
            queue.add(start);
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            while (!queue.isEmpty()) {
                int cur = queue.poll();
                if (cur == target) break;
                int r = cur / COLS, c = cur % COLS;
                for (int[] dd : dirs) {
                    int nr = r + dd[0], nc = c + dd[1];
                    if (nr < 0 || nc < 0 || nr >= ROWS || nc >= COLS || wall[nr][nc]) continue;
                    int ni = nr * COLS + nc;
                    if (prev[ni] != -1) continue;
                    prev[ni] = cur;
                    queue.add(ni);
                }
            }
            if (prev[target] == -1) return out;
            for (int cur = target; cur != start; cur = prev[cur]) out.add(0, new int[]{cur / COLS, cur % COLS});
            return out;
        }
    }

    // ------------------------------------------------------------------ sound (synthesized, no files)
    static class Sound {
        static final float RATE = 22050;
        final Map<String, Clip[]> clips = new HashMap<>();
        final Map<String, Integer> next = new HashMap<>();
        boolean ok = true;

        Sound() {
            try {
                add("RIFLE", noise(0.09, 0.6, 0.0), 4);
                add("SMG", noise(0.06, 0.5, 0.0), 4);
                add("SHOTGUN", noise(0.22, 0.8, 0.002), 2);
                add("SNIPER", noise(0.35, 0.9, 0.003), 2);
                add("boom", noise(0.8, 1.0, 0.006), 2);
                add("hit", tone(0.05, 180, 0.4), 3);
                add("reload", tone(0.08, 900, 0.25), 2);
                add("throw", tone(0.06, 400, 0.2), 2);
                add("pickup", tone(0.12, 1200, 0.3), 2);
                add("win", tone(0.6, 660, 0.4), 1);
            } catch (Exception | Error e) {
                ok = false; // no audio device: play silently
            }
        }

        void add(String name, byte[] data, int voices) throws Exception {
            AudioFormat f = new AudioFormat(RATE, 8, 1, true, false);
            Clip[] arr = new Clip[voices];
            for (int i = 0; i < voices; i++) {
                arr[i] = AudioSystem.getClip();
                arr[i].open(f, data, 0, data.length);
            }
            clips.put(name, arr);
        }

        /** White noise with a fast decay; lowpass > 0 makes it deeper (more "boom"). */
        static byte[] noise(double secs, double vol, double lowpass) {
            Random r = new Random(1);
            byte[] b = new byte[(int) (RATE * secs)];
            double prev = 0, k = lowpass > 0 ? 0.08 : 1;
            for (int i = 0; i < b.length; i++) {
                double env = Math.pow(1 - i / (double) b.length, 3);
                double n = r.nextDouble() * 2 - 1;
                prev += (n - prev) * k;
                b[i] = (byte) (Math.max(-1, Math.min(1, prev * env * vol * (lowpass > 0 ? 2.5 : 1))) * 127);
            }
            return b;
        }

        static byte[] tone(double secs, double freq, double vol) {
            byte[] b = new byte[(int) (RATE * secs)];
            for (int i = 0; i < b.length; i++) {
                double env = 1 - i / (double) b.length;
                b[i] = (byte) (Math.sin(2 * Math.PI * freq * i / RATE) * env * vol * 127);
            }
            return b;
        }

        void play(String name) {
            if (!ok) return;
            Clip[] arr = clips.get(name);
            if (arr == null) return;
            int i = next.merge(name, 1, Integer::sum) % arr.length;
            Clip c = arr[i];
            c.stop();
            c.setFramePosition(0);
            c.start();
        }
    }

    // ------------------------------------------------------------------ main
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("Frontline Duel");
            Frontline game = new Frontline();
            f.add(game);
            f.pack();
            f.setResizable(false);
            f.setLocationRelativeTo(null);
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.setVisible(true);
            game.requestFocusInWindow();
        });
    }
}
