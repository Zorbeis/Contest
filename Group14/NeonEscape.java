//仮置き、前回のgpt案をそのままコードにしたもの
package Group14;

import javafx.application.Application;
import javafx.application.Application;
import javafx.animation.AnimationTimer;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.Glow;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;
import java.util.*;

public class NeonEscape extends Application {

    // # = 壁、S = 開始地点、E = ゴール
    // o = コイン、H = シールド、F = 敵停止、M = 敵
    static final String[] MAP = {
        "#################",
        "#S#E#....o......#",
        "#.#.#.#######.#.#",
        "#.#..o..#...#..o#",
        "#.#######.#.#.###",
        "#o.H....#.#.#...#",
        "#.#.#.#.#.#.#.#.#",
        "#...#.#o.F#.#.#.#",
        "#####.#####.###.#",
        "#...#.....#o..#o#",
        "#.#.#.#.#.###.#.#",
        "#.#..o..#......M#",
        "#################"
    };

    static final int W = 17;
    static final int H = 13;
    static final int SIZE = 40;
    static final int TOP = 88;

    static final int[][] DIR = {
        {0,-1}, {0,1}, {-1,0}, {1,0}
    };

    static final Color BG = Color.web("#050811");
    static final Color CYAN = Color.web("#69EFFF");
    static final Color PINK = Color.web("#FF6BBA");
    static final Color GOLD = Color.web("#FFDB71");
    static final Color GREEN = Color.web("#82F6AF");
    static final Color PURPLE = Color.web("#B9A3FF");

    record Cell(int x, int y) {}

    static class Actor {
        Cell cell, target;
        double x, y;
        int direction = -1;
        int queued = -1;

        Actor(Cell c) {
            cell = c;
            x = c.x();
            y = c.y();
        }

        boolean advance(double distance) {
            if (target == null) return false;

            double d = Math.hypot(
                target.x() - x,
                target.y() - y
            );

            if (d <= distance) {
                cell = target;
                x = cell.x();
                y = cell.y();
                target = null;
                return true;
            }

            x += (target.x() - x) * distance / d;
            y += (target.y() - y) * distance / d;

            return false;
        }
    }

    enum Mode {
        READY, PLAYING, PAUSED, WON, LOST
    }

    Mode mode = Mode.READY;

    final Set<Cell> coins = new HashSet<>();

    Cell start, exit, spawn, shieldCell, freezeCell;
    Actor player, enemy;

    int totalCoins;

    boolean shield, shieldTaken, freezeTaken;

    double elapsed, freeze, immunity, enemyDelay;

    long lastFrame;

    final Canvas canvas =
        new Canvas(W * SIZE, TOP + H * SIZE + 52);

    final GraphicsContext g =
        canvas.getGraphicsContext2D();

    @Override
    public void start(Stage stage) {

        reset();

        Scene scene =
            new Scene(new StackPane(canvas));

        scene.setOnKeyPressed(e -> {

            KeyCode key = e.getCode();

            switch (key) {
                case UP, W, K -> input(0);
                case DOWN, S, J -> input(1);
                case LEFT, A, H -> input(2);
                case RIGHT, D, L -> input(3);

                case ENTER, SPACE -> toggle();

                case ESCAPE -> {
                    if (mode == Mode.PLAYING)
                        mode = Mode.PAUSED;
                    else if (mode == Mode.PAUSED)
                        mode = Mode.PLAYING;
                }

                case R -> {
                    reset();
                    mode = Mode.PLAYING;
                }

                default -> {}
            }
        });

        stage.setTitle("NEON ESCAPE");
        stage.setScene(scene);
        stage.setResizable(false);
        stage.show();

        stage.focusedProperty().addListener(
            (obs, old, now) -> {
                if (!now && mode == Mode.PLAYING)
                    mode = Mode.PAUSED;
            }
        );

        new AnimationTimer() {
            public void handle(long now) {

                if (lastFrame == 0)
                    lastFrame = now;

                double dt = Math.min(
                    (now - lastFrame) / 1e9, 0.1
                );

                lastFrame = now;

                while (dt > 0 && mode == Mode.PLAYING) {
                    double step = Math.min(dt, 1.0 / 120);
                    update(step);
                    dt -= step;
                }

                draw();
            }
        }.start();
    }

    // ゲームの初期化
    void reset() {

        coins.clear();

        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {

                Cell c = new Cell(x, y);

                switch (MAP[y].charAt(x)) {
                    case 'S' -> start = c;
                    case 'E' -> exit = c;
                    case 'M' -> spawn = c;
                    case 'H' -> shieldCell = c;
                    case 'F' -> freezeCell = c;
                    case 'o' -> coins.add(c);
                }
            }
        }

        totalCoins = coins.size();

        player = new Actor(start);
        enemy = new Actor(spawn);

        shield = shieldTaken = freezeTaken = false;

        elapsed = freeze = immunity = 0;
        enemyDelay = 3;

        mode = Mode.READY;
    }

    // 開始・一時停止・再開
    void toggle() {

        if (mode == Mode.PLAYING) {
            mode = Mode.PAUSED;
            return;
        }

        if (mode == Mode.WON || mode == Mode.LOST)
            reset();

        mode = Mode.PLAYING;
    }

    // 通行可能なマスか判定
    static boolean floor(Cell c) {

        return c.x() >= 0 && c.x() < W
            && c.y() >= 0 && c.y() < H
            && MAP[c.y()].charAt(c.x()) != '#';
    }

    static Cell neighbor(Cell c, int dir) {

        return new Cell(
            c.x() + DIR[dir][0],
            c.y() + DIR[dir][1]
        );
    }

    // 移動方向の入力
    void input(int dir) {

        if (mode != Mode.PLAYING)
            return;

        if (player.target != null) {
            player.queued = dir;
        } else {
            player.direction = dir;
            nextPlayerCell();
        }
    }

    // 壁にぶつかるまで移動
    void nextPlayerCell() {

        if (player.direction < 0)
            return;

        Cell next = neighbor(
            player.cell, player.direction
        );

        if (floor(next)) {

            player.target = next;

        } else {

            player.direction = player.queued;
            player.queued = -1;

            if (player.direction >= 0) {

                Cell queued = neighbor(
                    player.cell, player.direction
                );

                if (floor(queued))
                    player.target = queued;
                else
                    player.direction = -1;
            }
        }
    }

    // BFSによる最短経路探索
    static Cell bfs(Cell from, Cell to) {

        if (from.equals(to) ||
            !floor(from) || !floor(to))
            return null;

        Queue<Cell> queue = new ArrayDeque<>();
        Map<Cell, Cell> parent = new HashMap<>();

        queue.add(from);
        parent.put(from, null);

        while (!queue.isEmpty()) {

            Cell c = queue.remove();

            if (c.equals(to)) {

                while (!parent.get(c).equals(from))
                    c = parent.get(c);

                return c;
            }

            for (int d = 0; d < 4; d++) {

                Cell n = neighbor(c, d);

                if (floor(n) &&
                    !parent.containsKey(n)) {

                    parent.put(n, c);
                    queue.add(n);
                }
            }
        }

        return null;
    }

    // アイテム取得
    void collect() {

        coins.remove(player.cell);

        if (!shieldTaken &&
            player.cell.equals(shieldCell)) {

            shieldTaken = true;
            shield = true;
        }

        if (!freezeTaken &&
            player.cell.equals(freezeCell)) {

            freezeTaken = true;
            freeze = 3;
        }
    }

    // 敵との接触判定
    void collide() {

        if (mode != Mode.PLAYING || immunity > 0)
            return;

        if (Math.hypot(
            player.x - enemy.x,
            player.y - enemy.y
        ) > .53)
            return;

        if (shield) {

            shield = false;
            immunity = 1.3;

            enemy = new Actor(spawn);
            enemyDelay = 1.2;

        } else {

            mode = Mode.LOST;
        }
    }

    // ゲームの更新処理
    void update(double dt) {

        elapsed += dt;

        immunity = Math.max(0, immunity - dt);
        freeze = Math.max(0, freeze - dt);

        boolean arrived = player.advance(dt / .052);

        if (arrived)
            collect();

        collide();

        if (mode != Mode.PLAYING)
            return;

        if (arrived) {

            if (player.cell.equals(exit)) {

                mode = Mode.WON;

                System.out.println(
                    "GAME CLEAR! Score: " + score()
                );

                return;
            }

            nextPlayerCell();
        }

        // 敵の追跡処理
        if (freeze <= 0) {

            enemyDelay -= dt;

            enemy.advance(dt / .14);

            if (enemyDelay <= 0 &&
                enemy.target == null) {

                enemy.target = bfs(
                    enemy.cell, player.cell
                );

                enemyDelay = Math.max(
                    .32, .65 - elapsed * .003
                );
            }
        }

        collide();
    }

    // スコア計算
    int score() {

        return (totalCoins - coins.size()) * 100
            + (mode == Mode.WON
                ? 1000 + Math.max(
                    0, 1200 - (int)elapsed * 10
                )
                : 0);
    }

    double px(double x) {
        return (x + .5) * SIZE;
    }

    double py(double y) {
        return TOP + (y + .5) * SIZE;
    }

    // 円の描画
    void dot(double x, double y,
             double r, Color color) {

        g.setFill(color);

        g.fillOval(
            x - r, y - r, 2 * r, 2 * r
        );
    }

    // 文字の描画
    void text(String message, double x,
              double y, int size, Color color) {

        g.setFont(
            Font.font(
                "Consolas", FontWeight.BOLD, size
            )
        );

        g.setFill(color);
        g.fillText(message, x, y);
    }

    // アイテムの描画
    void item(Cell c, String label, Color color) {

        double x = px(c.x());
        double y = py(c.y());

        g.setStroke(color);
        g.setLineWidth(2);

        g.strokeOval(x - 13, y - 13, 26, 26);

        g.setTextAlign(TextAlignment.CENTER);
        text(label, x, y + 6, 17, color);
        g.setTextAlign(TextAlignment.LEFT);
    }

    // ゲーム画面の描画
    void draw() {

        g.setEffect(null);
        g.setFill(BG);

        g.fillRect(
            0, 0,
            canvas.getWidth(),
            canvas.getHeight()
        );

        text("NEON ESCAPE", 16, 30, 27, CYAN);

        text(
            "COINS " + (totalCoins - coins.size())
            + "/" + totalCoins
            + "    SCORE " + score()
            + "    TIME "
            + String.format(Locale.ROOT, "%.1f", elapsed)
            + "s",
            16, 60, 17, Color.WHITE
        );

        // 壁と通路
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {

                if (!floor(new Cell(x, y))) {

                    g.setFill(Color.web("#101C33"));

                    g.fillRect(
                        x * SIZE,
                        TOP + y * SIZE,
                        SIZE, SIZE
                    );

                    g.setStroke(Color.web("#3167A6"));
                    g.setLineWidth(1);

                    g.strokeRect(
                        x * SIZE + .5,
                        TOP + y * SIZE + .5,
                        SIZE - 1, SIZE - 1
                    );

                } else {

                    dot(
                        px(x), py(y), 1,
                        Color.web("#14273C")
                    );
                }
            }
        }

        // ネオン発光
        g.setEffect(new Glow(.7));

        // コイン・ゴール・アイテム
        for (Cell c : coins)
            dot(px(c.x()), py(c.y()), 5, GOLD);

        item(exit, "E", GREEN);

        if (!shieldTaken)
            item(shieldCell, "S", CYAN);

        if (!freezeTaken)
            item(freezeCell, "F", PURPLE);

        // プレイヤー
        double x = px(player.x);
        double y = py(player.y);

        dot(x, y, 10, CYAN);
        dot(x - 3, y - 2, 2, BG);
        dot(x + 3, y - 2, 2, BG);

        if (shield || immunity > 0) {

            g.setStroke(CYAN);
            g.setLineWidth(2);

            g.strokeOval(
                x - 15, y - 15, 30, 30
            );
        }

        // 敵キャラクター
        double ex = px(enemy.x);
        double ey = py(enemy.y);

        g.setFill(freeze > 0 ? PURPLE : PINK);

        g.fillPolygon(
            new double[]{ex, ex+13, ex, ex-13},
            new double[]{ey-13, ey, ey+13, ey},
            4
        );

        dot(ex - 4, ey - 1, 2, BG);
        dot(ex + 4, ey - 1, 2, BG);

        g.setEffect(null);

        text(
            "ARROWS / WASD   SPACE: START/PAUSE   R: RETRY",
            14, TOP + H * SIZE + 20,
            13, Color.LIGHTGRAY
        );

        text(
            "F: FREEZE 3s   S: SHIELD   E: EXIT"
            + (shield ? "   SHIELD ON" : "")
            + (freeze > 0
                ? "   FROZEN " + (int)Math.ceil(freeze) + "s"
                : ""),
            14, TOP + H * SIZE + 40, 13, CYAN
        );

        // 開始・終了画面
        if (mode != Mode.PLAYING) {

            g.setFill(Color.rgb(3, 7, 17, .82));

            g.fillRect(
                0, TOP, W * SIZE, H * SIZE
            );

            g.setTextAlign(TextAlignment.CENTER);

            String title = switch (mode) {
                case READY -> "READY?";
                case PAUSED -> "PAUSED";
                case WON -> "ESCAPED!";
                case LOST -> "CAUGHT!";
                default -> "";
            };

            text(
                title,
                W * SIZE / 2.0,
                TOP + H * SIZE / 2.0,
                42,
                mode == Mode.LOST ? PINK : CYAN
            );

            text(
                "PRESS SPACE TO "
                + (mode == Mode.PAUSED ? "RESUME" : "PLAY"),
                W * SIZE / 2.0,
                TOP + H * SIZE / 2.0 + 40,
                17, Color.WHITE
            );

            g.setTextAlign(TextAlignment.LEFT);
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}