package com.example.flappychess.model;

public class Birb {
    public static final int DASH_STEPS = 10, DASH_COOLDOWN_STEPS = 108;
    /** Multipliers for acceleration/speed, gravity/fall cap, and flap strength. */
    public enum Weight {
        NONE(1, 1, 1), PAWN(.98, 1.02, .99), KNIGHT(.92, 1.08, .97),
        BISHOP(.92, 1.08, .97), ROOK(.86, 1.14, .95), QUEEN(.80, 1.20, .93), KING(.76, 1.24, .92);
        final double travel, fall, flap;
        Weight(double travel, double fall, double flap) { this.travel = travel; this.fall = fall; this.flap = flap; }
    }
    public record Motion(double x, double y, double velocityX, double velocityY,
            Weight weight, int dashSteps, int dashCooldown, int facing, int dashDirection) {
        public Motion at(double x, double y) {
            return new Motion(x, y, velocityX, velocityY, weight, dashSteps, dashCooldown, facing, dashDirection);
        }
        public Motion(double x, double y, double velocityX, double velocityY) {
            this(x, y, velocityX, velocityY, Weight.NONE, 0, 0, 1, 1);
        }
    }
    // Logical pixels per 60 Hz step (acceleration is pixels per step squared).
    // A flap climbs about one 100px square; horizontal travel is 216px/second.
    private static final double GRAVITY = 0.12;
    private static final double JUMP_SPEED = 5.0;
    private static final double HORIZONTAL_MOVE_SPEED = 3.6;
    private static final double MAX_FALL_SPEED = 4.2;
    private static final double HORIZONTAL_ACCELERATION = 0.36;
    private static final double HORIZONTAL_TURN_ACCELERATION = 0.54;
    private static final double HORIZONTAL_FRICTION = 0.946;
    private static final double MIN_HORIZONTAL_SPEED = 0.01;

    private double x;
    private double y;
    private double velocityX;
    private double velocityY;
    private int horizontalInput;
    private int stunSteps;
    private Weight weight = Weight.NONE;
    private int dashSteps, dashCooldown, facing = 1, dashDirection = 1;

    public void setWeight(Weight weight) { this.weight = weight; }
    public Weight getWeight() { return weight; }
    public int getDashSteps() { return dashSteps; }
    public int getDashCooldown() { return dashCooldown; }
    public boolean isDashing() { return dashSteps > 0; }
    public boolean dash() {
        if (isStunned() || dashCooldown > 0) return false;
        dashDirection = horizontalInput != 0 ? horizontalInput : Math.abs(velocityX) > .01 ? (velocityX < 0 ? -1 : 1) : facing;
        facing = dashDirection;
        dashSteps = DASH_STEPS;
        dashCooldown = DASH_COOLDOWN_STEPS;
        return true;
    }
    private void restoreFlight(Motion motion) {
        weight = motion.weight();
        dashSteps = motion.dashSteps();
        dashCooldown = motion.dashCooldown();
        facing = motion.facing();
        dashDirection = motion.dashDirection();
    }

    private final double width;
    private final double height;
    private final int gravityDirection;

    public Birb(double x, double y, double width, double height) {
        this(x, y, width, height, 1);
    }

    public Birb(double x, double y, double width, double height, int gravityDirection) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.gravityDirection = gravityDirection < 0 ? -1 : 1;
        this.velocityX = 0;
        this.velocityY = 0;
        this.horizontalInput = 0;
    }

    public void jump() {
        if (stunSteps > 0) {
            return;
        }
        velocityY = -gravityDirection * JUMP_SPEED * weight.flap;
    }

    public void setHorizontalInput(int direction) {
        horizontalInput = Integer.compare(direction, 0);
        if (horizontalInput != 0) facing = horizontalInput;
    }

    public void update() {
        velocityY += GRAVITY * weight.fall * gravityDirection;
        velocityY = capFallSpeed(velocityY);
        updateHorizontalVelocity();
        if (dashSteps > 0) dashSteps--;
        if (dashCooldown > 0) dashCooldown--;
        if (stunSteps > 0) {
            stunSteps--;
        }

        x += velocityX;
        y += velocityY;
    }

    private double capFallSpeed(double velocity) {
        if (gravityDirection > 0) {
            return Math.min(velocity, MAX_FALL_SPEED * weight.fall);
        }

        return Math.max(velocity, -MAX_FALL_SPEED * weight.fall);
    }

    private void updateHorizontalVelocity() {
        if (dashSteps > 0 && stunSteps == 0) {
            velocityX = dashDirection * HORIZONTAL_MOVE_SPEED * 2 * weight.travel;
            return;
        }
        int effectiveInput = stunSteps > 0 ? 0 : horizontalInput;
        double cruiseSpeed = HORIZONTAL_MOVE_SPEED * weight.travel;
        if (effectiveInput != 0) {
            double targetVelocity = effectiveInput * cruiseSpeed;
            double acceleration = Math.signum(velocityX) == -effectiveInput
                    ? HORIZONTAL_TURN_ACCELERATION
                    : HORIZONTAL_ACCELERATION;

            velocityX = moveToward(velocityX, targetVelocity, acceleration * weight.travel);
        } else {
            // Shed excess burst speed at least as quickly as holding forward.
            // During stun the impact supplies the recoil.
            if (stunSteps == 0 && Math.abs(velocityX) > cruiseSpeed) {
                velocityX = moveToward(velocityX, Math.copySign(cruiseSpeed, velocityX),
                        HORIZONTAL_ACCELERATION * weight.travel);
            }
            velocityX *= HORIZONTAL_FRICTION;
        }

        if (effectiveInput == 0 && Math.abs(velocityX) < MIN_HORIZONTAL_SPEED) {
            velocityX = 0;
        }
    }

    private double moveToward(double current, double target, double maxDelta) {
        if (current < target) {
            return Math.min(current + maxDelta, target);
        }
        return Math.max(current - maxDelta, target);
    }

    public void constrainToBounds(double maxWidth, double maxHeight) {
        if (x <= 0) {
            x = 0;
            velocityX = Math.max(0, velocityX);
        } else if (x + width >= maxWidth) {
            x = maxWidth - width;
            velocityX = Math.min(0, velocityX);
        }

        if (y <= 0) {
            y = 0;
            velocityY = Math.max(0, velocityY);
        } else if (y + height >= maxHeight) {
            y = maxHeight - height;
            velocityY = Math.min(0, velocityY);
        }
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getVelocityY() {
        return velocityY;
    }

    public double getVelocityX() {
        return velocityX;
    }

    public double getWidth() {
        return width;
    }

    public double getHeight() {
        return height;
    }

    public void setY(double y) {
        this.y = y;
    }

    public void setVelocityX(double x) {
        this.velocityX = x;
    }

    public boolean overlaps(Birb other) {
        return x < other.x + other.width && x + width > other.x
                && y < other.y + other.height && y + height > other.y;
    }

    public void applyBump(double offsetX, double offsetY, double vx, double vy, int stun, double maxWidth, double maxHeight) {
        dashSteps = 0;
        x += offsetX;
        y += offsetY;
        velocityX = vx;
        velocityY = vy;
        stunSteps = Math.max(stunSteps, Math.max(0, stun));
        constrainToBounds(maxWidth, maxHeight);
    }

    public void stun(int steps) {
        stunSteps = Math.max(0, steps);
        if (stunSteps > 0) dashSteps = 0;
    }

    public boolean isStunned() {
        return stunSteps > 0;
    }

    public int getStunSteps() {
        return stunSteps;
    }

    public Motion snapshot() { return new Motion(x, y, velocityX, velocityY, weight, dashSteps, dashCooldown, facing, dashDirection); }

    public void restore(Motion motion) {
        x = motion.x();
        y = motion.y();
        velocityX = motion.velocityX();
        velocityY = motion.velocityY();
        stunSteps = 0;
        restoreFlight(motion);
    }

    public void reconcile(Motion motion, double blend) {
        restoreFlight(motion);
        x += (motion.x() - x) * blend;
        y += (motion.y() - y) * blend;
        velocityX = motion.velocityX();
        velocityY = motion.velocityY();
    }
}
