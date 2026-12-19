import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Star Dodger - a small arcade game written in plain Java (Swing/AWT only, no libraries).
 *
 * Fly your ship, collect glowing energy orbs for points and dodge falling meteors.
 * The game speeds up as your score grows.
 *
 * Controls: Arrow keys / WASD to move, P to pause, Enter to start or restart.
 * Run:      java src/Game.java
 */
public class Game extends JPanel implements ActionListener, KeyListener {

    // ---- Settings ----
    static final int WIDTH = 800;
    static final int HEIGHT = 600;
    static final int FPS = 60;

    enum State { MENU, PLAYING, PAUSED, GAME_OVER }

    // ---- Game objects ----
    static class Entity {
        double x, y, vx, vy;
        int size;

        Entity(double x, double y, int size) {
            this.x = x;
            this.y = y;
            this.size = size;
        }

        void update() {
            x += vx;
            y += vy;
        }

        boolean collides(Entity o) {
            double dx = (x + size / 2.0) - (o.x + o.size / 2.0);
            double dy = (y + size / 2.0) - (o.y + o.size / 2.0);
            double r = (size + o.size) / 2.0 * 0.8; // slightly forgiving hitbox
            return dx * dx + dy * dy < r * r;
        }
    }

    static class Star {
        double x, y, speed;
        Star(double x, double y, double speed) { this.x = x; this.y = y; this.speed = speed; }
    }

    private final Timer timer = new Timer(1000 / FPS, this);
    private final Random rng = new Random();
    private final boolean[] keys = new boolean[256];

    private State state = State.MENU;
    private Entity player;
    private final List<Entity> meteors = new ArrayList<>();
    private final List<Entity> orbs = new ArrayList<>();
    private final List<Star> stars = new ArrayList<>();

    private int score;
    private int highScore;
    private int lives;
    private int invincibleTicks;
    private long ticks;

    public Game() {
        setPreferredSize(new Dimension(WIDTH, HEIGHT));
        setBackground(Color.BLACK);
        setFocusable(true);
        addKeyListener(this);

        for (int i = 0; i < 120; i++) {
            stars.add(new Star(rng.nextInt(WIDTH), rng.nextInt(HEIGHT), 0.5 + rng.nextDouble() * 2.5));
        }
        resetGame();
        timer.start();
    }

    private void resetGame() {
        player = new Entity(WIDTH / 2.0 - 15, HEIGHT - 80, 30);
        meteors.clear();
        orbs.clear();
        score = 0;
        lives = 3;
        invincibleTicks = 0;
        ticks = 0;
    }

    /** Difficulty grows with score. */
    private double difficulty() {
        return 1.0 + score / 250.0;
    }

    // ---- Game loop ----
    @Override
    public void actionPerformed(ActionEvent e) {
        updateStars();
        if (state == State.PLAYING) {
            updateGame();
        }
        repaint();
    }

    private void updateStars() {
        for (Star s : stars) {
            s.y += s.speed * (state == State.PLAYING ? difficulty() : 1);
            if (s.y > HEIGHT) {
                s.y = 0;
                s.x = rng.nextInt(WIDTH);
            }
        }
    }

    private void updateGame() {
        ticks++;

        // Player movement
        double speed = 6;
        player.vx = 0;
        player.vy = 0;
        if (keys[KeyEvent.VK_LEFT] || keys[KeyEvent.VK_A]) player.vx = -speed;
        if (keys[KeyEvent.VK_RIGHT] || keys[KeyEvent.VK_D]) player.vx = speed;
        if (keys[KeyEvent.VK_UP] || keys[KeyEvent.VK_W]) player.vy = -speed;
        if (keys[KeyEvent.VK_DOWN] || keys[KeyEvent.VK_S]) player.vy = speed;
        player.update();
        player.x = Math.max(0, Math.min(WIDTH - player.size, player.x));
        player.y = Math.max(0, Math.min(HEIGHT - player.size, player.y));

        // Spawning
        double d = difficulty();
        if (rng.nextDouble() < 0.025 * d) {
            int size = 20 + rng.nextInt(40);
            Entity m = new Entity(rng.nextInt(WIDTH - size), -size, size);
            m.vy = (2 + rng.nextDouble() * 3) * d;
            m.vx = rng.nextDouble() * 2 - 1;
            meteors.add(m);
        }
        if (rng.nextDouble() < 0.015) {
            Entity o = new Entity(rng.nextInt(WIDTH - 16), -16, 16);
            o.vy = 2.5 * Math.sqrt(d);
            orbs.add(o);
        }

        // Meteors
        if (invincibleTicks > 0) invincibleTicks--;
        for (Iterator<Entity> it = meteors.iterator(); it.hasNext(); ) {
            Entity m = it.next();
            m.update();
            if (m.y > HEIGHT) {
                it.remove();
                score += 1; // small reward for surviving
            } else if (invincibleTicks == 0 && m.collides(player)) {
                it.remove();
                lives--;
                invincibleTicks = FPS * 2; // 2 seconds of safety
                if (lives <= 0) {
                    highScore = Math.max(highScore, score);
                    state = State.GAME_OVER;
                    return;
                }
            }
        }

        // Orbs
        for (Iterator<Entity> it = orbs.iterator(); it.hasNext(); ) {
            Entity o = it.next();
            o.update();
            if (o.y > HEIGHT) {
                it.remove();
            } else if (o.collides(player)) {
                it.remove();
                score += 25;
            }
        }
    }

    // ---- Rendering ----
    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Starfield
        for (Star s : stars) {
            int b = (int) Math.min(255, 80 + s.speed * 60);
            g.setColor(new Color(b, b, b));
            int sz = s.speed > 2 ? 2 : 1;
            g.fillRect((int) s.x, (int) s.y, sz, sz);
        }

        if (state == State.MENU) {
            drawCentered(g, "STAR DODGER", 60, Color.CYAN, -60);
            drawCentered(g, "Collect orbs, dodge meteors", 22, Color.WHITE, 0);
            drawCentered(g, "Arrows/WASD to move  -  P to pause", 18, Color.LIGHT_GRAY, 40);
            drawCentered(g, "Press ENTER to start", 24, Color.YELLOW, 100);
            return;
        }

        // Orbs
        for (Entity o : orbs) {
            g.setColor(new Color(80, 255, 160, 90));
            g.fillOval((int) o.x - 4, (int) o.y - 4, o.size + 8, o.size + 8);
            g.setColor(new Color(120, 255, 190));
            g.fillOval((int) o.x, (int) o.y, o.size, o.size);
        }

        // Meteors
        for (Entity m : meteors) {
            g.setColor(new Color(130, 90, 60));
            g.fillOval((int) m.x, (int) m.y, m.size, m.size);
            g.setColor(new Color(90, 60, 40));
            g.fillOval((int) m.x + m.size / 4, (int) m.y + m.size / 4, m.size / 4, m.size / 4);
            g.fillOval((int) m.x + m.size / 2, (int) m.y + m.size / 2, m.size / 5, m.size / 5);
        }

        // Player (blinks while invincible)
        if (invincibleTicks == 0 || (invincibleTicks / 5) % 2 == 0) {
            drawShip(g, (int) player.x, (int) player.y, player.size);
        }

        // HUD
        g.setFont(new Font("Monospaced", Font.BOLD, 18));
        g.setColor(Color.WHITE);
        g.drawString("Score: " + score, 15, 25);
        g.drawString("Best: " + highScore, 15, 48);
        g.setColor(Color.RED);
        g.drawString("Lives: " + "\u2665 ".repeat(Math.max(0, lives)), WIDTH - 170, 25);

        if (state == State.PAUSED) {
            drawCentered(g, "PAUSED", 48, Color.YELLOW, 0);
            drawCentered(g, "Press P to resume", 20, Color.WHITE, 40);
        } else if (state == State.GAME_OVER) {
            g.setColor(new Color(0, 0, 0, 160));
            g.fillRect(0, 0, WIDTH, HEIGHT);
            drawCentered(g, "GAME OVER", 56, Color.RED, -40);
            drawCentered(g, "Score: " + score + "   Best: " + highScore, 24, Color.WHITE, 10);
            drawCentered(g, "Press ENTER to play again", 22, Color.YELLOW, 60);
        }
    }

    private void drawShip(Graphics2D g, int x, int y, int s) {
        // Engine flame
        int flicker = (int) (ticks % 6);
        g.setColor(Color.ORANGE);
        g.fillPolygon(new int[]{x + s / 3, x + s / 2, x + 2 * s / 3},
                      new int[]{y + s, y + s + 8 + flicker, y + s}, 3);
        // Body
        g.setColor(new Color(80, 170, 255));
        g.fillPolygon(new int[]{x + s / 2, x + s, x}, new int[]{y, y + s, y + s}, 3);
        // Cockpit
        g.setColor(Color.WHITE);
        g.fillOval(x + s / 2 - 4, y + s / 2 - 2, 8, 10);
    }

    private void drawCentered(Graphics2D g, String text, int size, Color color, int yOffset) {
        g.setFont(new Font("SansSerif", Font.BOLD, size));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(color);
        g.drawString(text, (WIDTH - fm.stringWidth(text)) / 2, HEIGHT / 2 + yOffset);
    }

    // ---- Input ----
    @Override
    public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        if (k < keys.length) keys[k] = true;

        if (k == KeyEvent.VK_ENTER && (state == State.MENU || state == State.GAME_OVER)) {
            resetGame();
            state = State.PLAYING;
        } else if (k == KeyEvent.VK_P) {
            if (state == State.PLAYING) state = State.PAUSED;
            else if (state == State.PAUSED) state = State.PLAYING;
        } else if (k == KeyEvent.VK_ESCAPE) {
            System.exit(0);
        }
    }

    @Override
    public void keyReleased(KeyEvent e) {
        int k = e.getKeyCode();
        if (k < keys.length) keys[k] = false;
    }

    @Override
    public void keyTyped(KeyEvent e) { }

    // ---- Entry point ----
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Star Dodger");
            Game game = new Game();
            frame.add(game);
            frame.pack();
            frame.setResizable(false);
            frame.setLocationRelativeTo(null);
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setVisible(true);
            game.requestFocusInWindow();
        });
    }
}
