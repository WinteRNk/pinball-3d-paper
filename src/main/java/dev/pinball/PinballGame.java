package dev.pinball;

import java.util.Arrays;

/** Simulación determinista en unidades del tablero. El eje Y positivo apunta cuesta arriba. */
final class PinballGame {
    static final double WIDTH = 3.0;
    static final double LENGTH = 5.0;
    static final double DIVIDER = 2.66;
    static final double DIVIDER_END = 4.23;
    static final double LAUNCH_X = 2.83;
    static final double LAUNCH_Y = 0.45;
    static final double RADIUS = 0.087;
    static final double ARM_LENGTH = 0.60;
    static final double ARM_RADIUS = 0.067;
    static final double PIVOT_Y = 0.76;
    static final double[] PIVOT_X = {0.53, 2.13};
    static final double[][] BUMPERS = {{0.74, 3.02}, {1.88, 3.02}, {1.31, 3.85}};
    static final double[][] RAILS = {{0.12, 3.82, 0.48, 4.12}, {2.60, 3.49, 2.34, 3.70}};
    static final double[][] POSTS = {{0.52, 1.78}, {2.14, 1.78}};
    static final double RAIL_RADIUS = 0.052;
    static final double POST_RADIUS = 0.095;
    static final double POST_HALF_LENGTH = 0.025;
    static final double[][] TARGETS = {{0.39, 2.32}, {2.30, 2.36}, {2.15, 4.43}};
    static final double TARGET_RADIUS = 0.21;
    static final int MAX_EXTRA_BALLS = 2;
    private static final int ALL_TARGETS = (1 << TARGETS.length) - 1;
    static final double BUMPER_RADIUS = 0.24;
    static final double[][] GUIDES = {{0.08, 1.38, 0.51, 0.83}, {2.58, 1.38, 2.15, 0.83}};
    // Alterna ángulos de salida comprobados para lanzar hacia ambos lados del tablero.
    private static final double[][] SERVES = {
        {-13.60, -5.00}, {-12.80, -2.50}, {-13.60, -3.00},
        {-11.20, -3.00}, {-14.00, -1.50}
    };
    private static final double STEP = 0.0025;
    private static final double SWING_SPEED = 31;
    private static final double HOLD_SECONDS = 0.115;
    private static final double PULSE_SECONDS = 0.17;

    record Settings(double maxSpeed, double gravity, double friction, double bumperForce,
                    double flipperForce, double launchSpeed, int balls, int[] points) {
        Settings {
            points = points.clone();
        }
    }

    enum Phase { READY, LAUNCH, FIELD, FINISHED }

    final Settings settings;
    private final double drag;
    final double[] angle = {-0.42, Math.PI + 0.42};
    private final double[] pulse = new double[2];
    private final boolean[] touching = new boolean[BUMPERS.length];
    Phase phase = Phase.READY;
    int ball = 1;
    int extraBalls;
    int completedBanks;
    int targetMask;
    int targetHits;
    private int previousTarget = -1;
    private int stuckTicks;
    private double lastProgressX, lastProgressY;
    private static final int STUCK_TICKS = 60;
    private static final double PROGRESS_DISTANCE = .07;
    long score;
    int bumperHits;
    final int[] hitsThisTick = new int[BUMPERS.length];
    double x = LAUNCH_X;
    double y = LAUNCH_Y;
    double vx;
    double vy;

    PinballGame(Settings settings) {
        this.settings = settings;
        drag = StrictMath.exp(-settings.friction() * STEP);
    }

    int totalBalls() {
        return settings.balls() + extraBalls;
    }

    boolean launch() {
        if (phase != Phase.READY) return false;
        phase = Phase.LAUNCH;
        vy = settings.launchSpeed();
        return true;
    }

    void flip(int side) {
        if (phase != Phase.FINISHED && pulse[side] == 0) pulse[side] = PULSE_SECONDS;
    }

    void tick() {
        Arrays.fill(hitsThisTick, 0);
        if (phase == Phase.FINISHED) return;
        if (phase == Phase.READY && pulse[0] == 0 && pulse[1] == 0
                && angle[0] == -0.42 && angle[1] == Math.PI + 0.42) return;
        for (int step = 0; step < 20; step++) advance();
        if (phase != Phase.FIELD) return;
        if (stuckTicks == 0
                || Math.hypot(x - lastProgressX, y - lastProgressY) >= PROGRESS_DISTANCE) {
            lastProgressX = x;
            lastProgressY = y;
            stuckTicks = 1;
        } else if (++stuckTicks >= STUCK_TICKS) {
            loseBall();
        }
    }

    private void advance() {
        double leftSpeed = swing(0);
        double rightSpeed = swing(1);
        if (phase != Phase.LAUNCH && phase != Phase.FIELD) return;

        vx *= drag;
        vy = (vy - settings.gravity() * STEP) * drag;
        limitSpeed();
        x += vx * STEP;
        y += vy * STEP;

        if (phase == Phase.LAUNCH) {
            if (y >= LENGTH - 0.20) {
                // El riel curvo desvía el saque por la parte superior del tablero.
                double[] serve = SERVES[(ball - 1) % SERVES.length];
                double strength = settings.launchSpeed() / 15.0;
                y = LENGTH - 0.20;
                phase = Phase.FIELD;
                vx = serve[0] * strength;
                vy = serve[1] * strength;
            } else if (vy <= 0) {
                resetBall();
            }
            return;
        }

        if (y < -RADIUS) {
            loseBall();
            return;
        }

        if (x < RADIUS) {
            x = RADIUS;
            vx = Math.abs(vx) * 0.81;
        }
        if (x > WIDTH - RADIUS) {
            x = WIDTH - RADIUS;
            vx = -Math.abs(vx) * 0.81;
        }
        if (y > LENGTH - RADIUS) {
            y = LENGTH - RADIUS;
            vy = -Math.abs(vy) * 0.81;
        }
        // Cuando la bola empieza a cruzar el riel de retorno, mantenla del lado del tablero.
        if (y < DIVIDER_END + RADIUS && x > DIVIDER - RADIUS) {
            x = DIVIDER - RADIUS;
            if (vx > 0) vx *= -0.82;
        }

        for (double[] guide : GUIDES) {
            segment(guide[0], guide[1], guide[2], guide[3], 0.043, 0, 0);
        }
        for (double[] rail : RAILS) {
            segment(rail[0], rail[1], rail[2], rail[3], RAIL_RADIUS, 0, 0);
        }
        for (double[] post : POSTS) {
            segment(post[0], post[1] - POST_HALF_LENGTH, post[0], post[1] + POST_HALF_LENGTH,
                    POST_RADIUS, 0, 0);
        }
        for (int i = 0; i < BUMPERS.length; i++) bumper(i);
        targets();
        flipper(0, leftSpeed);
        flipper(1, rightSpeed);
        limitSpeed();
    }

    private double swing(int side) {
        double rest = side == 0 ? -0.42 : Math.PI + 0.42;
        double raised = side == 0 ? 0.50 : Math.PI - 0.50;
        double target = pulse[side] > PULSE_SECONDS - HOLD_SECONDS ? raised : rest;
        pulse[side] = Math.max(0, pulse[side] - STEP);
        double delta = clamp(target - angle[side], -SWING_SPEED * STEP, SWING_SPEED * STEP);
        angle[side] += delta;
        return delta / STEP;
    }

    private void flipper(int side, double angularVelocity) {
        double pivot = PIVOT_X[side];
        segment(pivot, PIVOT_Y, pivot + Math.cos(angle[side]) * ARM_LENGTH,
                PIVOT_Y + Math.sin(angle[side]) * ARM_LENGTH, ARM_RADIUS,
                angularVelocity, settings.flipperForce());
    }

    private void segment(double ax, double ay, double bx, double by, double radius,
                         double angularVelocity, double strength) {
        double dx = bx - ax;
        double dy = by - ay;
        double t = clamp(((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy), 0, 1);
        double px = t * dx;
        double py = t * dy;
        double nx = x - ax - px;
        double ny = y - ay - py;
        double distance = Math.hypot(nx, ny);
        double reach = RADIUS + radius;
        if (distance >= reach) return;
        nx = distance > 1e-9 ? nx / distance : -dy / Math.hypot(dx, dy);
        ny = distance > 1e-9 ? ny / distance : dx / Math.hypot(dx, dy);
        x = ax + px + nx * reach;
        y = ay + py + ny * reach;

        // La punta se mueve más rápido que el pivote. Solo se transfiere energía si la palanca y la bola se acercan.
        double surfaceNormalSpeed = angularVelocity * (-py * nx + px * ny);
        double closing = vx * nx + vy * ny - surfaceNormalSpeed;
        if (closing < 0) {
            double impulse = -1.64 * closing + Math.max(0, surfaceNormalSpeed) * strength;
            vx += nx * impulse;
            vy += ny * impulse;
        }
    }

    private void bumper(int index) {
        double bx = BUMPERS[index][0];
        double by = BUMPERS[index][1];
        double dx = x - bx;
        double dy = y - by;
        double distance = Math.hypot(dx, dy);
        double reach = RADIUS + BUMPER_RADIUS;
        if (distance > reach + 0.018) touching[index] = false;
        if (distance >= reach) return;

        double nx = distance > 1e-9 ? dx / distance : 0;
        double ny = distance > 1e-9 ? dy / distance : -1;
        x = bx + nx * reach;
        y = by + ny * reach;
        double normalSpeed = vx * nx + vy * ny;
        double impulse = Math.max(0, -1.78 * normalSpeed);
        if (!touching[index]) {
            touching[index] = true;
            score += settings.points()[index];
            bumperHits++;
            hitsThisTick[index]++;
            impulse += settings.bumperForce();
        }
        vx += impulse * nx;
        vy += impulse * ny;
    }

    private void targets() {
        double reach = TARGET_RADIUS + RADIUS;
        for (int index = 0; index < TARGETS.length; index++) {
            int flag = 1 << index;
            if ((targetMask & flag) != 0) continue;
            double dx = x - TARGETS[index][0];
            double dy = y - TARGETS[index][1];
            if (dx * dx + dy * dy > reach * reach) {
                if (previousTarget == index) previousTarget = -1;
                continue;
            }
            if (previousTarget == index) continue;

            targetMask |= flag;
            targetHits++;
            score += 250;
            if (targetMask == ALL_TARGETS) {
                targetMask = 0;
                completedBanks++;
                score += 1000;
                if (extraBalls < MAX_EXTRA_BALLS) extraBalls++;
                // Después del reinicio, la última luz no vuelve a activarse hasta que la bola salga de ella.
                previousTarget = index;
            }
            return;
        }
    }

    private void loseBall() {
        if (ball >= totalBalls()) phase = Phase.FINISHED;
        else {
            ball++;
            resetBall();
        }
    }

    private void resetBall() {
        stuckTicks = 0;
        phase = Phase.READY;
        previousTarget = -1;
        x = LAUNCH_X;
        y = LAUNCH_Y;
        vx = 0;
        vy = 0;
        Arrays.fill(touching, false);
    }

    private void limitSpeed() {
        double speed = Math.hypot(vx, vy);
        if (speed > settings.maxSpeed()) {
            vx *= settings.maxSpeed() / speed;
            vy *= settings.maxSpeed() / speed;
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.min(max, Math.max(min, value));
    }
}
