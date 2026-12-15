package dev.pinball;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.joml.Matrix4f;

final class PinballTable {
    static final Component IDLE_SIGN = Component.text("Clic derecho para jugar");
    private static final double SLOPE = 0.145;
    private static final float TILT = (float) Math.atan(SLOPE);
    private static final float STRETCH = (float) Math.hypot(1, SLOPE);
    final UUID worldId;
    final int id;
    final double x;
    final double y;
    final double z;
    final int fx;
    final int fz;
    final int minX;
    final int maxX;
    final int minZ;
    final int maxZ;
    private final float yaw;
    private final List<Entity> entities = new ArrayList<>();
    private final BlockDisplay[] arms = new BlockDisplay[2];
    private final double[] shownAngles = new double[2];
    private final List<Interaction> controls = new ArrayList<>();
    private ItemDisplay ball;
    private int ballInterpolation;
    private TextDisplay sign;
    private final BlockDisplay[] targetLights = new BlockDisplay[PinballGame.TARGETS.length];
    private int shownTargets;
    private Component shownSign;
    private double shownBallX;
    private double shownBallY;
    Player player;
    PinballGame game;
    long lastLeft = Long.MIN_VALUE;
    long lastRight = Long.MIN_VALUE;
    int idleTicks;
    long retrySpawnAt;

    PinballTable(int id, UUID worldId, double x, double y, double z, int fx, int fz) {
        this.id = id;
        this.worldId = worldId;
        this.x = x;
        this.y = y;
        this.z = z;
        this.fx = fx;
        this.fz = fz;
        yaw = (float) Math.atan2(-fx, -fz);
        double farX = x + fx * 5.28;
        double farZ = z + fz * 5.28;
        minX = floor(Math.min(x - fx * 0.20, farX) + Math.min(fz * 0.15, -fz * 3.16));
        maxX = floor(Math.max(x - fx * 0.20, farX) + Math.max(fz * 0.15, -fz * 3.16));
        minZ = floor(Math.min(z - fz * 0.20, farZ) + Math.min(-fx * 0.15, fx * 3.16));
        maxZ = floor(Math.max(z - fz * 0.20, farZ) + Math.max(-fx * 0.15, fx * 3.16));
    }

    private static int floor(double position) {
        return (int) Math.floor(position);
    }

    boolean overlaps(PinballTable other) {
        return worldId.equals(other.worldId)
                && Math.abs(y - other.y) < 3
                && minX <= other.maxX && maxX >= other.minX
                && minZ <= other.maxZ && maxZ >= other.minZ;
    }

    boolean usesChunk(int cx, int cz) {
        return cx >= (minX >> 4) && cx <= (maxX >> 4)
                && cz >= (minZ >> 4) && cz <= (maxZ >> 4);
    }

    boolean loaded(World world) {
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) return false;
            }
        }
        return true;
    }

    boolean inFront(Player candidate) {
        if (!candidate.getWorld().getUID().equals(worldId)) return false;
        Location loc = candidate.getLocation();
        double across = -(loc.getX() - x) * fz + (loc.getZ() - z) * fx;
        double uphill = (loc.getX() - x) * fx + (loc.getZ() - z) * fz;
        return across >= -0.5 && across <= 3.5 && uphill >= -3.4 && uphill <= 0.38
                && Math.abs(loc.getY() - (y - 0.72)) <= 1.55;
    }

    double distanceSquared(Location pos) {
        double dx = pos.getX() - (x - 1.5 * fz);
        double dz = pos.getZ() - (z + 1.5 * fx);
        return dx * dx + dz * dz + (pos.getY() - y) * (pos.getY() - y);
    }

    boolean visible() {
        return sign != null && sign.isValid();
    }

    boolean owns(Entity target) {
        return controls.contains(target);
    }

    void spawn(World world, int interpolation) {
        try {
            spawnCabinet(world);
            spawnPlayfield(world);
            for (int side = 0; side < arms.length; side++) {
                shownAngles[side] = restAngle(side);
                arms[side] = display(world, side == 0 ? Material.LIGHT_BLUE_CONCRETE : Material.MAGENTA_CONCRETE,
                        arm(side, shownAngles[side]), interpolation);
            }
            shownBallX = PinballGame.LAUNCH_X;
            shownBallY = PinballGame.LAUNCH_Y;
            ballInterpolation = interpolation;
            ball = world.spawn(ballPosition(world, shownBallX, shownBallY), ItemDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setItemStack(new ItemStack(Material.SNOWBALL));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                entity.setBillboard(Display.Billboard.CENTER);
                entity.setTransformationMatrix(new Matrix4f().scaling(0.22f));
                entity.setTeleportDuration(interpolation);
            });
            entities.add(ball);
            textDisplay(world, 1.19, 0.82f).text(Component.text("NEON PINBALL",
                    net.kyori.adventure.text.format.NamedTextColor.AQUA,
                    net.kyori.adventure.text.format.TextDecoration.BOLD));
            sign = textDisplay(world, 0.81, 0.62f);
            show(IDLE_SIGN);
            for (double depth : new double[] {0.92, 2.48}) {
                Interaction hitbox = world.spawn(position(world, 1.5, depth, -0.12), Interaction.class, entity -> {
                    entity.setPersistent(false);
                    entity.setInteractionWidth(2.92f);
                    entity.setInteractionHeight(0.68f);
                    entity.setResponsive(false);
                });
                entities.add(hitbox);
                controls.add(hitbox);
            }
        } catch (RuntimeException exception) {
            despawn();
            throw exception;
        }
    }

    private void spawnCabinet(World world) {
        box(world, Material.POLISHED_DEEPSLATE, -0.12, -0.12, -0.27, 3.24, 0.27, 5.30);
        for (double legX : new double[] {0.10, 2.70}) {
            for (double legY : new double[] {0.35, 4.64}) {
                Matrix4f legs = plane(legX, legY, -0.72 - SLOPE * legY)
                        .rotateX(-TILT).scale(0.19f, (float) (0.52 + SLOPE * legY), 0.19f)
                        .translate(0, 0, -1);
                display(world, Material.POLISHED_BLACKSTONE, legs, 0);
            }
        }
        box(world, Material.POLISHED_BLACKSTONE, -0.12, 4.98, 0.16, 3.24, 0.88, 0.27);
        box(world, Material.PURPLE_CONCRETE, 0, 0.0, -0.012, 3, 0.013, 5);
        box(world, Material.BLACK_CONCRETE, 0.10, 0.135, 0.002, 2.45, 0.013, 0.35);
        box(world, Material.POLISHED_BLACKSTONE, 2.68, 0.16, 0.004, 0.30, 0.012, 4.56);
        box(world, Material.LIGHT_BLUE_CONCRETE, 2.74, 0.24, 0.017, 0.18, 0.018, 0.38);
        box(world, Material.IRON_BLOCK, -0.10, -0.12, 0, 0.10, 0.24, 5.20);
        box(world, Material.IRON_BLOCK, 3.00, -0.12, 0, 0.10, 0.24, 5.20);
        box(world, Material.IRON_BLOCK, 0, 5, 0, 3, 0.24, 0.15);
        box(world, Material.YELLOW_CONCRETE, 2.62, 0, 0, 0.08, 0.16, PinballGame.DIVIDER_END);
        box(world, Material.RED_CONCRETE, -0.1, -0.18, -0.18, 3.2, 0.09, 0.12);
        arcadeTrim(world);
    }

    private void spawnPlayfield(World world) {
        for (double[] rail : PinballGame.RAILS) {
            double dx = rail[2] - rail[0];
            double dy = rail[3] - rail[1];
            display(world, Material.ORANGE_CONCRETE, bar(rail[0], rail[1], 0.018,
                    Math.atan2(dy, dx), Math.hypot(dx, dy), PinballGame.RAIL_RADIUS * 2, 0.15), 0);
        }
        for (double[] post : PinballGame.POSTS) {
            double radius = PinballGame.POST_RADIUS;
            double depth = radius + PinballGame.POST_HALF_LENGTH;
            box(world, Material.POLISHED_BLACKSTONE, post[0] - radius, post[1] - depth,
                    0.01, radius * 2, 0.14, depth * 2);
            box(world, Material.SEA_LANTERN, post[0] - radius * 0.75, post[1] - radius * 0.75,
                    0.15, radius * 1.5, 0.038, radius * 1.5);
        }
        for (int index = 0; index < targetLights.length; index++) {
            double[] center = PinballGame.TARGETS[index];
            box(world, Material.GOLD_BLOCK, center[0] - 0.19, center[1] - 0.19, 0.008, 0.38, 0.013, 0.38);
            targetLights[index] = display(world, Material.ORANGE_CONCRETE,
                    plane(center[0], center[1], 0.016).rotateY((float) (Math.PI / 4))
                        .scale(0.23f, 0.019f, 0.23f).translate(-0.5f, 0, -0.5f), 0);
        }
        shownTargets = 0;
        for (double[] guide : PinballGame.GUIDES) {
            double dx = guide[2] - guide[0];
            double dy = guide[3] - guide[1];
            display(world, Material.IRON_BLOCK, bar(guide[0], guide[1], 0.015,
                    Math.atan2(dy, dx), Math.hypot(dx, dy), 0.086, 0.12), 0);
        }
        for (double[] center : PinballGame.BUMPERS) {
            box(world, Material.MAGENTA_CONCRETE, center[0] - 0.27, center[1] - 0.27,
                    0.002, 0.54, 0.024, 0.54);
            for (int i = 0; i < 4; i++) {
                double angle = i * Math.PI / 4;
                display(world, Material.GOLD_BLOCK, bar(center[0] - 0.22 * Math.cos(angle),
                        center[1] - 0.22 * Math.sin(angle), 0.01, angle, 0.44, 0.19, 0.15), 0);
            }
            box(world, Material.SEA_LANTERN, center[0] - 0.10, center[1] - 0.10,
                    0.15, 0.20, 0.06, 0.20);
        }
    }

    void despawn() {
        for (Entity entity : entities) entity.remove();
        entities.clear();
        controls.clear();
        sign = null;
        shownSign = null;
    }

    void show(Component message) {
        if (sign != null && !message.equals(shownSign)) {
            sign.text(message);
            shownSign = message;
        }
    }

    void render() {
        if (game == null || !visible()) return;
        showTargets(game.targetMask);
        for (int side = 0; side < arms.length; side++) {
            if (game.angle[side] != shownAngles[side]) {
                shownAngles[side] = game.angle[side];
                animate(arms[side], arm(side, shownAngles[side]));
            }
        }
        moveBall(game.x, game.y, game.phase == PinballGame.Phase.READY);
    }

    void resetVisuals() {
        if (!visible()) return;
        for (int side = 0; side < arms.length; side++) {
            shownAngles[side] = restAngle(side);
            animate(arms[side], arm(side, shownAngles[side]));
        }
        showTargets(0);
        moveBall(PinballGame.LAUNCH_X, PinballGame.LAUNCH_Y, true);
    }

    private TextDisplay textDisplay(World world, double height, float size) {
        TextDisplay panel = world.spawn(position(world, 1.5, 4.35, height), TextDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setShadowed(true);
            entity.setTransformationMatrix(new Matrix4f().scaling(size));
        });
        entities.add(panel);
        return panel;
    }

    private void showTargets(int mask) {
        int changed = shownTargets ^ mask;
        for (int index = 0; index < targetLights.length; index++) {
            int flag = 1 << index;
            if ((changed & flag) == 0) continue;
            Material material = (mask & flag) == 0 ? Material.ORANGE_CONCRETE : Material.SEA_LANTERN;
            targetLights[index].setBlock(material.createBlockData());
        }
        shownTargets = mask;
    }

    private void arcadeTrim(World world) {
        // Las tiras del gabinete quedan fuera de la superficie de colisión; las incrustaciones van al ras del tablero.
        box(world, Material.LIGHT_BLUE_CONCRETE, -0.13, -0.08, 0.05, 0.05, 0.07, 5.2);
        box(world, Material.MAGENTA_CONCRETE, 3.08, -0.08, 0.05, 0.05, 0.07, 5.2);
        box(world, Material.LIGHT_BLUE_CONCRETE, -0.08, 4.97, 0.99, 3.16, 0.07, 0.21);
        box(world, Material.MAGENTA_CONCRETE, -0.08, 4.96, 0.20, 3.16, 0.08, 0.14);
        box(world, Material.MAGENTA_CONCRETE, 0.0, -0.16, -0.25, 3.00, 0.07, 0.08);
        box(world, Material.CYAN_CONCRETE, 2.71, 0.18, 0.019, 0.030, 0.010, 4.08);

        for (double depth : new double[] {1.9, 2.22}) {
            display(world, Material.LIGHT_BLUE_CONCRETE, bar(1.02, depth, 0.006, 0.48, 0.35, 0.046, 0.013), 0);
            display(world, Material.MAGENTA_CONCRETE, bar(1.64, depth, 0.006, Math.PI - 0.48, 0.35, 0.046, 0.013), 0);
        }
        double center = (PinballGame.PIVOT_X[0] + PinballGame.PIVOT_X[1]) / 2;
        box(world, Material.BLACK_CONCRETE, center - 0.18, 0.02, 0.004, 0.36, 0.018, 0.43);
        box(world, Material.MAGENTA_CONCRETE, center - 0.19, 0.15, 0.007, 0.025, 0.020, 0.29);
        box(world, Material.MAGENTA_CONCRETE, center + 0.165, 0.15, 0.007, 0.025, 0.020, 0.29);
    }

    private void moveBall(double across, double uphill, boolean immediate) {
        if (across == shownBallX && uphill == shownBallY) return;
        shownBallX = across;
        shownBallY = uphill;
        ball.setTeleportDuration(immediate ? 0 : ballInterpolation);
        ball.teleport(ballPosition(ball.getWorld(), across, uphill));
    }

    private static double restAngle(int side) {
        return side == 0 ? -0.42 : Math.PI + 0.42;
    }

    private static void animate(Display entity, Matrix4f pose) {
        entity.setTransformationMatrix(pose);
        entity.setInterpolationDelay(0);
    }

    Location position(World world, double across, double uphill, double elevation) {
        return new Location(world, x - fz * across + fx * uphill,
                y + SLOPE * uphill + elevation, z + fx * across + fz * uphill);
    }

    private Matrix4f plane(double across, double uphill, double height) {
        return new Matrix4f()
                .translation((float) (-fz * across + fx * uphill),
                        (float) (SLOPE * uphill + height), (float) (fx * across + fz * uphill))
                .rotateY(yaw).rotateX(TILT);
    }

    private Matrix4f bar(double x, double y, double height, double angle,
                         double length, double width, double thickness) {
        return plane(x, y, height).rotateY((float) angle)
                .scale((float) length, (float) thickness, (float) width).translate(0, 0, -0.5f);
    }

    private Matrix4f arm(int side, double angle) {
        return bar(PinballGame.PIVOT_X[side], PinballGame.PIVOT_Y, 0.025, angle,
                PinballGame.ARM_LENGTH, PinballGame.ARM_RADIUS * 2, 0.12);
    }

    private Location ballPosition(World world, double across, double uphill) {
        return position(world, across, uphill, 0.108 + Math.min(0, uphill) * 2.2);
    }

    private void box(World world, Material material, double x, double y, double elevation,
                     double width, double height, double length) {
        Matrix4f pose = plane(x, y, elevation)
                .scale((float) width, (float) height, (float) length * STRETCH)
                .translate(0, 0, -1);
        display(world, material, pose, 0);
    }

    private BlockDisplay display(World world, Material material, Matrix4f pose, int interpolation) {
        BlockDisplay display = world.spawn(new Location(world, x, y, z), BlockDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setBlock(material.createBlockData());
            entity.setTransformationMatrix(pose);
            entity.setDisplayWidth(0);
            entity.setDisplayHeight(0);
            entity.setInterpolationDuration(interpolation);
        });
        entities.add(display);
        return display;
    }
}
