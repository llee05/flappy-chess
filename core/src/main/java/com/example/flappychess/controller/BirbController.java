package com.example.flappychess.controller;

import com.example.flappychess.model.Birb;
import com.badlogic.gdx.Input.Keys;

public class BirbController {
    public record InputState(boolean left, boolean right, boolean jump, boolean dash) {
        public InputState(boolean left, boolean right, boolean jump) { this(left, right, jump, false); }
    }

    private final Birb bird;
    private final double maxWidth;
    private final double maxHeight;
    private final int leftKey;
    private final int rightKey;
    private final int jumpKey;

    private boolean dashPressed;
    private boolean jumpPressed;
    private boolean leftPressed;
    private boolean rightPressed;

    public BirbController(Birb bird, double maxWidth, double maxHeight) {
        this(bird, maxWidth, maxHeight, Keys.A, Keys.D, Keys.SPACE);
    }

    public BirbController(Birb bird, double maxWidth, double maxHeight, int leftKey, int rightKey, int jumpKey) {
        this.bird = bird;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.leftKey = leftKey;
        this.rightKey = rightKey;
        this.jumpKey = jumpKey;
    }

    public void handleKeyPressed(int keyCode) {
        if (keyCode == (leftKey == Keys.A ? Keys.S : Keys.DOWN)) {
            if (!dashPressed) { bird.setHorizontalInput(getHorizontalInput()); bird.dash(); }
            dashPressed = true;
        }
        if (keyCode == jumpKey) {
            if (!jumpPressed) {
                bird.jump();
            }
            jumpPressed = true;
        }

        if (keyCode == leftKey) {
            leftPressed = true;
        }

        if (keyCode == rightKey) {
            rightPressed = true;
        }
    }

    public void handleKeyReleased(int keyCode) {
        if (keyCode == (leftKey == Keys.A ? Keys.S : Keys.DOWN)) dashPressed = false;
        if (keyCode == jumpKey) {
            jumpPressed = false;
        }

        if (keyCode == leftKey) {
            leftPressed = false;
        }

        if (keyCode == rightKey) {
            rightPressed = false;
        }
    }

    public void update() {
        bird.setHorizontalInput(getHorizontalInput());
        bird.update();
        bird.constrainToBounds(maxWidth, maxHeight);
    }

    public InputState snapshotInput() {
        return new InputState(leftPressed, rightPressed, jumpPressed, dashPressed);
    }

    public void restoreInput(InputState state) {
        leftPressed = state.left();
        rightPressed = state.right();
        jumpPressed = state.jump();
        dashPressed = state.dash();
    }

    private int getHorizontalInput() {
        if (leftPressed == rightPressed) {
            return 0;
        }

        return leftPressed ? -1 : 1;
    }
}
