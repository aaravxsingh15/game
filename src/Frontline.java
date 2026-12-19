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
        final int id; final String name; final Color color, dark;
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

    void newMatch() {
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
    }

    // ------------------------------------------------------------------ loop
    @Override
    public void actionPerformed(ActionEvent e) {
        if (state == State.PLAYING) update();
        else updateParticles();
        pressedOnce.clear();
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

        // Movement: soldier faces the direction they move.
        double dx = 0, dy = 0;
        if (down(p.up)) dy -= 1;
        if (down(p.down)) dy += 1;
        if (down(p.left)) dx -= 1;
        if (down(p.right)) dx += 1;
        if (dx != 0 || dy != 0) {
            double len = Math.hypot(dx, dy);
            double speed = p.weapon == Weapon.SNIPER ? 2.2 : p.weapon == Weapon.SMG ? 3.0 : 2.6;
            if (inWater(p.x, p.y)) speed *= 0.5;
            moveWithCollision(p, dx / len * speed, dy / len * speed);
            double target = Math.atan2(dy, dx);
            p.angle = turnToward(p.angle, target, 0.35);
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
        } else if (tapped(p.reload, p.altReload) && p.mag < p.weapon.mag && p.reserve != 0) {
            startReload(p);
        }

        // Shooting
        if (down(p.fire, p.altFire) && p.cooldown == 0 && p.reloadTicks == 0) {
            if (p.mag > 0) shoot(p);
            else if (p.reserve != 0) startReload(p);
            else { p.giveWeapon(Weapon.RIFLE); addFeed(p.name + " is out of ammo", Color.GRAY); }
        }

        // Grenades
        if (tapped(p.nade, p.altNade) && p.grenades > 0) {
            p.grenades--;
            Grenade g = new Grenade();
            g.owner = p; g.fuse = (int) (FPS * 1.6);
            g.x = p.x + Math.cos(p.angle) * 14; g.y = p.y + Math.sin(p.angle) * 14;
            g.vx = Math.cos(p.angle) * 7; g.vy = Math.sin(p.angle) * 7;
            grenades.add(g);
            sound.play("throw");
        }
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
        for (int i = 0; i < w.pellets; i++) {
            double a = p.angle + (rng.nextDouble() - 0.5) * 2 * w.spread;
            double spd = w.speed * (w.pellets > 1 ? 0.8 + rng.nextDouble() * 0.4 : 1);
            Bullet b = new Bullet();
            b.x = mx; b.y = my; b.vx = Math.cos(a) * spd; b.vy = Math.sin(a) * spd;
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

        if (state == State.MENU) drawMenu(g);
        else if (state == State.PAUSED) overlay(g, "PAUSED", "P resume   -   M quit to menu", Color.YELLOW);
        else if (state == State.OVER) {
            Player w = p1.kills >= KILLS_TO_WIN ? p1 : p2;
            overlay(g, w.name + " WINS", p1.kills + " - " + p2.kills + "      ENTER rematch   -   M change map", w.color);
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
        g.setColor(p1.color); g.drawString("ALPHA", MAP_W / 2 - 100, 25);
        g.setColor(Color.WHITE); g.drawString(score, MAP_W / 2 - fm.stringWidth(score) / 2, 25);
        g.setColor(p2.color); g.drawString("BRAVO", MAP_W / 2 + 100 - fm.stringWidth("BRAVO"), 25);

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
        String keys = p == p1 ? "WASD move  F/Space shoot  G/Q grenade  R/E reload"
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
        centered(g, "2-player top-down shooter   -   first to " + KILLS_TO_WIN + " kills wins", 18, Color.LIGHT_GRAY, 155);

        // map selector
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(MAP_W / 2 - 300, 180, 600, 95, 16, 16);
        centered(g, "MAP  " + (mapIndex + 1) + " / " + MAPS.length, 14, Color.GRAY, 202);
        centered(g, "<    " + map.name() + "    >", 30, Color.WHITE, 238);
        centered(g, map.desc(), 15, Color.LIGHT_GRAY, 262);

        int y = 330;
        centered(g, "ALPHA (left)", 22, p1.color, y);
        centered(g, "WASD move   -   F or SPACE shoot   -   G or Q grenade   -   R or E reload", 16, Color.WHITE, y + 26);
        centered(g, "BRAVO (right)", 22, p2.color, y + 80);
        centered(g, "ARROWS move   -   /  shoot   -   .  grenade   -   ,  reload   (or Numpad 0 / 1 / 2)", 16, Color.WHITE, y + 106);

        centered(g, "You aim where you walk. Grab SHOTGUN, SMG and SNIPER pickups, health and grenades.", 15, Color.LIGHT_GRAY, y + 160);
        centered(g, "Stay out of fire for 4 seconds to regenerate health. Water slows you down.", 15, Color.LIGHT_GRAY, y + 182);

        if ((System.currentTimeMillis() / 500) % 2 == 0)
            centered(g, "Press ENTER to deploy", 26, Color.WHITE, y + 245);
        centered(g, "A / D  or  LEFT / RIGHT  pick map   -   P pause   -   M menu   -   ESC quit", 14, Color.GRAY, y + 275);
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
        } else if (state == State.MENU && (k == KeyEvent.VK_LEFT || k == KeyEvent.VK_A)) changeMap(-1);
        else if (state == State.MENU && (k == KeyEvent.VK_RIGHT || k == KeyEvent.VK_D)) changeMap(1);
        else if (k == KeyEvent.VK_ESCAPE) System.exit(0);
    }

    void changeMap(int dir) {
        mapIndex = (mapIndex + dir + MAPS.length) % MAPS.length;
        buildMap();
        sound.play("pickup");
    }

    @Override public void keyReleased(KeyEvent e) { held.remove(e.getKeyCode()); }
    @Override public void keyTyped(KeyEvent e) { }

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
