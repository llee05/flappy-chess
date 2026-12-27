package com.example.flappychess.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DashWeightTest {
    @Test void dashLastsTenStepsAndRequiresCooldownAndNewPress() {
        Birb bird = new Birb(300, 300, 50, 50);
        bird.setHorizontalInput(-1);
        assertTrue(bird.dash());
        for (int i = 0; i < 10; i++) { bird.update(); assertEquals(-7.2, bird.getVelocityX(), 1e-9); }
        assertFalse(bird.isDashing());
        assertEquals(98, bird.getDashCooldown());
        assertFalse(bird.dash());
        for (int i = 0; i < 98; i++) bird.update();
        assertTrue(bird.dash());
        bird.applyBump(0, 0, 1, 1, 18, 800, 800);
        assertFalse(bird.isDashing());
        for (int i = 0; i < 108; i++) bird.update();
        bird.stun(18);
        assertFalse(bird.dash());
    }

    @Test void dashFallsBackToTravelThenFacingAndScalesWithWeight() {
        Birb facing = new Birb(300, 300, 50, 50);
        facing.setHorizontalInput(-1); facing.setHorizontalInput(0);
        assertTrue(facing.dash()); facing.update();
        assertEquals(-7.2, facing.getVelocityX(), 1e-9);
        Birb travel = new Birb(300, 300, 50, 50);
        travel.setHorizontalInput(-1); travel.setHorizontalInput(0); travel.setVelocityX(1);
        travel.setWeight(Birb.Weight.KING);
        assertTrue(travel.dash()); travel.update();
        assertEquals(5.472, travel.getVelocityX(), 1e-9);
    }

    @Test void heavierPiecesSlowTravelAndFlapsAndIncreaseFallForBothGravities() {
        for (int gravity : new int[] {-1, 1}) {
            double speed = 10, fall = 0, flap = 10;
            for (Birb.Weight weight : Birb.Weight.values()) {
                Birb bird = new Birb(300, 300, 50, 50, gravity);
                bird.setWeight(weight);
                bird.jump();
                assertTrue(Math.abs(bird.getVelocityY()) <= flap);
                flap = Math.abs(bird.getVelocityY());
                bird.setHorizontalInput(1);
                for (int i = 0; i < 200; i++) bird.update();
                assertTrue(bird.getVelocityX() <= speed);
                assertTrue(Math.abs(bird.getVelocityY()) >= fall);
                speed = bird.getVelocityX(); fall = Math.abs(bird.getVelocityY());
                assertTrue(bird.dash());
                Birb copy = new Birb(0, 0, 50, 50, gravity);
                copy.restore(bird.snapshot());
                copy.setHorizontalInput(1);
                bird.update(); copy.update();
                assertEquals(bird.snapshot(), copy.snapshot());
            }
        }
    }

    @Test void everyWeightedPieceCanTravelBetweenEveryPairOfSquaresInBothBounds() {
        // Constructive route: climb to the anti-gravity edge while steering, stop,
        // then fall through the destination. This proves reachability independently of AI.
        for (int gravity : new int[] {-1, 1}) for (Birb.Weight weight : Birb.Weight.values()) {
            for (int from = 0; from < 64; from++) for (int to = 0; to < 64; to++) {
                Birb bird = new Birb((from % 8) * 100 + 25, (from / 8) * 100 + 25, 50, 50, gravity);
                bird.setWeight(weight);
                double targetX = (to % 8) * 100 + 25, targetY = (to / 8) * 100 + 25;
                boolean arrived = false;
                int parked = 0;
                for (int step = 0; step < 1600; step++) {
                    double error = targetX - bird.getX();
                    bird.setHorizontalInput(Math.abs(error - bird.getVelocityX() * 19) < 5 ? 0 : error - bird.getVelocityX() * 19 < 0 ? -1 : 1);
                    boolean atEdge = gravity == 1 ? bird.getY() < 5 : bird.getY() > 745;
                    if (Math.abs(error) < 15 && Math.abs(bird.getVelocityX()) < .3 && (atEdge || parked > 0)) parked++;
                    if (parked == 0 && step % 18 == 0) bird.jump();
                    bird.update(); bird.constrainToBounds(800, 800);
                    assertTrue(bird.getX() >= 0 && bird.getX() <= 750 && bird.getY() >= 0 && bird.getY() <= 750);
                    if (parked > 0 && Math.abs(bird.getX() - targetX) < 25 && Math.abs(bird.getY() - targetY) < 25) { arrived = true; break; }
                }
                assertTrue(arrived, gravity + " " + weight + " " + from + " -> " + to);
            }
        }
    }

    @Test void releasingAfterTheBurstKeepsMomentumButCoastsLessThanAFile() {
        for (Birb.Weight weight : Birb.Weight.values()) {
            for (int direction : new int[] {-1, 1}) {
                Birb bird = new Birb(375, 375, 50, 50, direction);
                bird.setWeight(weight);
                bird.setHorizontalInput(direction);
                assertTrue(bird.dash());
                for (int i = 0; i < Birb.DASH_STEPS; i++) bird.update();
                double release = bird.getX();
                bird.setHorizontalInput(0);
                bird.update();
                double firstStep = direction * bird.getVelocityX();
                assertTrue(firstStep > 0);
                for (int i = 0; i < 180; i++) bird.update();
                double coast = (bird.getX() - release) * direction;
                assertTrue(coast > firstStep && coast < 100, weight + " coast " + coast);
                assertEquals(0, bird.getVelocityX(), 1e-9);
            }
        }
    }
}
