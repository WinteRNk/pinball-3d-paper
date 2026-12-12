package dev.pinball;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;



final class PinballGameTest {
    private static final PinballGame.Settings DEFAULTS = settings(19, 2.8, 0.24, 3.0, 3);
    private static final PinballGame.Settings NEUTRAL = settings(28, 0, 0, 0, 3);

    private static PinballGame.Settings settings(double max, double gravity, double friction,
                                                  double bumperForce, int balls) {
        return new PinballGame.Settings(max, gravity, friction, bumperForce, 0.50, 15,
                balls, new int[] {100, 130, 230});
    }

    private static PinballGame field(PinballGame.Settings settings, double x, double y, double vx, double vy) {
        PinballGame game = new PinballGame(settings);
        game.phase = PinballGame.Phase.FIELD;
        game.x = x;
        game.y = y;
        game.vx = vx;
        game.vy = vy;
        return game;
    }

    @Test void stuckBallConsumesExactlyOneBall() {
        PinballGame game = field(NEUTRAL, 1.45, 1.1, 0, 0);
        for (int tick = 0; tick < 59; tick++) game.tick();
        assertEquals(1, game.ball);
        game.tick();
        assertEquals(2, game.ball);
        assertEquals(PinballGame.Phase.READY, game.phase);
    }

    @Test void unobstructedMovement() {
        PinballGame game = field(NEUTRAL, 1, 2, 2, 1);
        game.tick();
        assertEquals(1.10, game.x, 1e-10);
        assertEquals(2.05, game.y, 1e-10);
    }

    @Test void gravityAcceleratesTowardDrain() {
        PinballGame game = field(settings(19, 3.3, 0, 0, 3), 1.3, 2, 0, 0);
        game.tick();
        assertEquals(-0.165, game.vy, 1e-10);
        assertTrue(game.y < 2);
    }

    @Test void frictionSlowsBothAxes() {
        PinballGame game = field(settings(19, 0, 0.24, 0, 3), 1, 2, 4, 2);
        game.tick();
        assertEquals(4 * Math.exp(-0.24 * 0.05), game.vx, 1e-9);
        assertEquals(2 * Math.exp(-0.24 * 0.05), game.vy, 1e-9);
    }

    @Test void sideAndTopWallsReboundWithoutScoring() {
        PinballGame side = field(NEUTRAL, 0.1, 2, -7, 0);
        PinballGame top = field(NEUTRAL, 1.5, 4.88, 0, 7);
        side.tick();
        top.tick();
        assertEquals(5.67, side.vx, 1e-9);
        assertEquals(-5.67, top.vy, 1e-9);
        assertEquals(0, side.score + top.score);
    }

    @Test void dedicatedLaunchLaneStaysClosedFromPlayfield() {
        PinballGame game = field(NEUTRAL, 2.48, 2.1, 10, 0);
        game.tick();
        assertTrue(game.x <= PinballGame.DIVIDER - PinballGame.RADIUS);
        assertTrue(game.vx < 0);
    }

    @Test void bumpersKickAndAwardTheirOwnValues() {
        int[] expected = {100, 130, 230};
        for (int i = 0; i < expected.length; i++) {
            double[] center = PinballGame.BUMPERS[i];
            PinballGame game = field(DEFAULTS, center[0], center[1] - 0.45, 0, 4);
            game.tick();
            assertEquals(expected[i], game.score);
            assertEquals(1, game.bumperHits);
            assertTrue(game.vy < -4);
        }
    }

    @Test void sustainedBumperContactScoresOnceUntilSeparation() {
        PinballGame game = field(NEUTRAL, 0.74, 2.71, 0, 0);
        game.tick();
        game.y = 2.71;
        game.tick();
        assertEquals(100, game.score);
        game.y = 2.55;
        game.tick();
        game.y = 2.71;
        game.tick();
        assertEquals(200, game.score);
    }

    @Test void fastBumperAndFlipperContactsDoNotTunnel() {
        PinballGame bumper = field(NEUTRAL, 0.74, 2.43, 0, 900);
        PinballGame flipper = field(NEUTRAL, 0.86, 1.17, 0, -900);
        bumper.tick();
        flipper.tick();
        assertTrue(bumper.vy < 0 && bumper.score == 100);
        assertTrue(flipper.vy > 0 && flipper.y > 0.55);
        assertTrue(Math.hypot(bumper.vx, bumper.vy) <= 28.00001);
    }

    @Test void flippersAreIndependentAndReturnAutomatically() {
        PinballGame game = new PinballGame(DEFAULTS);
        double right = game.angle[1];
        game.flip(0);
        game.tick();
        assertEquals(0.50, game.angle[0], 1e-9);
        assertEquals(right, game.angle[1], 1e-9);
        game.flip(1);
        game.tick();
        assertEquals(Math.PI - 0.50, game.angle[1], 1e-9);
        for (int tick = 0; tick < 6; tick++) game.tick();
        assertEquals(-0.42, game.angle[0], 1e-9);
        assertEquals(right, game.angle[1], 1e-9);
    }

    @Test void centerDrainsEvenWithBothFlippersPulsing() {
        for (int delay = 0; delay < 5; delay++) {
            for (double offset : new double[] {-0.04, 0, 0.04}) {
                PinballGame game = field(DEFAULTS, 1.33 + offset, 1.55, 0, -4);
                for (int tick = 0; tick < 30 && game.phase == PinballGame.Phase.FIELD; tick++) {
                    if (tick >= delay) {
                        game.flip(0);
                        game.flip(1);
                    }
                    game.tick();
                }
                assertEquals(2, game.ball, "Center offset " + offset + ", delay " + delay);
                assertEquals(PinballGame.Phase.READY, game.phase);
            }
        }
    }

    @Test void targetBankAwardsPointsAndUpToTwoExtraBalls() {
        PinballGame game = field(settings(19, 0, 0, 0, 5), 1.3, 2.0, 0, 0);
        for (int cycle = 1; cycle <= 3; cycle++) {
            for (double[] target : PinballGame.TARGETS) {
                game.x = target[0];
                game.y = target[1];
                for (int tick = 0; tick < 4; tick++) game.tick();
            }
            assertEquals(cycle * 3, game.targetHits);
            assertEquals(cycle * 1750L, game.score);
            assertEquals(5 + Math.min(cycle, 2), game.totalBalls());
            assertEquals(0, game.targetMask);
        }
        game.ball = 5;
        game.x = 1.33;
        game.y = -0.12;
        game.tick();
        assertEquals(6, game.ball);
        assertEquals(PinballGame.Phase.READY, game.phase);
        game.phase = PinballGame.Phase.FIELD;
        game.ball = 7;
        game.y = -0.12;
        game.tick();
        assertEquals(PinballGame.Phase.FINISHED, game.phase);
    }

    @Test void railsAndPostsDeflectWithoutAwardingPoints() {
        PinballGame post = field(NEUTRAL, PinballGame.POSTS[0][0], 2.03, 0, -2);
        post.tick();
        assertTrue(post.vy > 0);
        assertEquals(0, post.score);

        PinballGame rail = field(NEUTRAL, 0.30, 4.29, 0, -10);
        rail.tick();
        assertTrue(rail.vy > -3 && Math.abs(rail.vx) > 1);
        assertEquals(0, rail.score);
    }

    @Test void repeatedInputsStillAllowFlipperToReturn() {
        PinballGame game = new PinballGame(DEFAULTS);
        for (int tick = 0; tick < 3; tick++) {
            game.flip(0);
            game.tick();
        }
        assertTrue(game.angle[0] < 0);
        game.flip(0);
        game.tick();
        assertEquals(-0.42, game.angle[0], 1e-9);
    }

    @Test void movingFlippersTransferMoreImpulseNearTheTip() {
        PinballGame near = field(NEUTRAL, 0.78, 0.88, 0, 0);
        PinballGame far = field(NEUTRAL, 1.13, 0.88, 0, 0);
        PinballGame right = field(NEUTRAL, 1.53, 0.88, 0, 0);
        near.flip(0);
        far.flip(0);
        right.flip(1);
        near.tick();
        far.tick();
        right.tick();
        assertTrue(near.vy > 0);
        assertTrue(far.vy > near.vy + 2);
        assertEquals(far.vy, right.vy, 1e-8);
        assertEquals(far.vx, -right.vx, 1e-8);
    }

    @Test void everyServeOpensAWindowToSaveTheBall() {
        var routes = new java.util.HashSet<String>();
        for (int ball = 1; ball <= 5; ball++) {
            PinballGame passive = serve(ball);
            while (passive.phase == PinballGame.Phase.LAUNCH) passive.tick();
            routes.add(passive.vx + "," + passive.vy);

            int elapsed = 0;
            PinballGame approach = serve(ball);
            int[] streak = new int[2];
            int best = 0;
            while (elapsed < 400 && (approach.phase == PinballGame.Phase.LAUNCH
                    || approach.phase == PinballGame.Phase.FIELD)) {
                boolean descendingInReach = approach.phase == PinballGame.Phase.FIELD
                        && approach.y < 1.7 && approach.y > 0.65 && approach.vy < 0;
                for (int side = 0; side < 2; side++) {
                    boolean saved = descendingInReach && returnsToField(ball, elapsed, side)
                            && !returnsToField(ball, elapsed, -1);
                    streak[side] = saved ? streak[side] + 1 : 0;
                    best = Math.max(best, streak[side]);
                }
                elapsed++;
                approach.tick();
            }
            assertTrue(best >= 8, "Expected at least eight consecutive playable ticks for serve " + ball);
        }
        assertEquals(5, routes.size());
    }

    private static PinballGame serve(int ball) {
        PinballGame game = new PinballGame(DEFAULTS);
        game.ball = ball;
        game.launch();
        return game;
    }

    private static boolean returnsToField(int ball, int elapsed, int side) {
        PinballGame game = serve(ball);
        for (int tick = 0; tick < elapsed; tick++) game.tick();
        if (side >= 0) game.flip(side);
        for (int tick = 0; tick < 15 && game.phase == PinballGame.Phase.FIELD; tick++) {
            game.tick();
            if (game.phase == PinballGame.Phase.FIELD && game.y > 1.65 && game.vy > 2) return true;
        }
        return false;
    }

    @Test void aLaunchEntersTheFieldAndCannotBeDuplicated() {
        PinballGame game = new PinballGame(DEFAULTS);
        assertTrue(game.launch());
        assertFalse(game.launch());
        for (int i = 0; i < 30 && game.phase == PinballGame.Phase.LAUNCH; i++) game.tick();
        assertEquals(PinballGame.Phase.FIELD, game.phase);
        assertTrue(game.vx < 0);
        assertFalse(game.launch());
    }

    @Test void launchAtSlowestAllowedSpeedStillClearsSteepestBoard() {
        var configuration = new PinballGame.Settings(12, 7, 0.8, 0, 0, 12, 3, new int[3]);
        PinballGame game = new PinballGame(configuration);
        assertTrue(game.launch());
        for (int i = 0; i < 40 && game.phase == PinballGame.Phase.LAUNCH; i++) game.tick();
        assertEquals(PinballGame.Phase.FIELD, game.phase);
    }

    @Test void drainAdvancesBallAndKeepsScore() {
        PinballGame game = field(DEFAULTS, 1.33, -0.06, 0, -4);
        game.score = 200;
        game.tick();
        assertEquals(2, game.ball);
        assertEquals(200, game.score);
        assertEquals(PinballGame.Phase.READY, game.phase);
        assertEquals(PinballGame.LAUNCH_X, game.x);
        assertEquals(PinballGame.LAUNCH_Y, game.y);
    }

    @Test void configuredBallCountFinishesTheGame() {
        PinballGame game = field(settings(19, 2.8, 0.24, 3, 1), 1.33, -0.06, 0, -4);
        game.tick();
        assertEquals(PinballGame.Phase.FINISHED, game.phase);
        assertFalse(game.launch());
    }

    @Test void completeGameIncludingEarnedBallsCanBeReplayed() {
        PinballGame game = new PinballGame(DEFAULTS);
        for (int ball = 1; ball <= game.totalBalls(); ball++) {
            assertEquals(ball, game.ball);
            assertTrue(game.launch());
            for (int i = 0; i < 900 && (game.phase == PinballGame.Phase.LAUNCH
                    || game.phase == PinballGame.Phase.FIELD); i++) game.tick();
            assertTrue(game.phase == PinballGame.Phase.READY || game.phase == PinballGame.Phase.FINISHED,
                    "Ball " + ball + " did not drain");
        }
        assertEquals(PinballGame.Phase.FINISHED, game.phase);
        assertTrue(game.score > 0, "The default launch should reach a bumper");
        PinballGame replay = new PinballGame(DEFAULTS);
        assertEquals(0, replay.score);
        assertEquals(1, replay.ball);
        assertTrue(replay.launch());
    }

    @Test void identicalInputsProduceIdenticalStates() {
        PinballGame first = new PinballGame(DEFAULTS);
        PinballGame second = new PinballGame(DEFAULTS);
        for (int tick = 0; tick < 1000; tick++) {
            for (PinballGame game : new PinballGame[] {first, second}) {
                game.launch();
                if (tick % 7 == 0) game.flip(0);
                if (tick % 9 == 0) game.flip(1);
                game.tick();
            }
            assertEquals(first.phase, second.phase);
            assertEquals(first.score, second.score);
            assertEquals(first.x, second.x);
            assertEquals(first.y, second.y);
            assertArrayEquals(first.angle, second.angle);
        }
    }
}
