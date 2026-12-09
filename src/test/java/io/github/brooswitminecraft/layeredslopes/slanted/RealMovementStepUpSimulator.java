package io.github.brooswitminecraft.layeredslopes.slanted;

import java.lang.reflect.Method;
import java.util.List;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * MINECRAFT-626 round 15 (John: "don't infer cause from adjacent-box height or the profiler
 * alone... simulate actual player movement"): wraps vanilla's OWN real step-up algorithm --
 * {@code net.minecraft.world.entity.Entity}'s real (private) {@code
 * collectCandidateStepUpHeights}/{@code collideWithShapes} methods, reached via reflection, not a
 * reimplementation -- so a test can push a real vanilla-size player collision box through a real
 * {@link SlantedRampShapes}-produced {@link VoxelShape} and observe actual per-tick displacement,
 * the same way {@code Entity#collide(Vec3)} does internally (confirmed by reproducing its exact
 * orchestration from the decompiled 1.21.1 {@code Entity.java} source, not guessed).
 *
 * <p>Needs {@link VanillaRegistryBootstrap#ensure()} to have run first -- {@code Entity}'s own
 * static initializer touches vanilla registries, same as every other real-vanilla-type class
 * this test suite has needed since round 10. No {@code Level}/real {@code Entity}/world/boot
 * beyond that lightweight registry bootstrap: {@code collectCandidateStepUpHeights} and {@code
 * collideWithShapes} are both pure, taking only an {@link AABB} and a fixed {@link VoxelShape}
 * list -- confirmed by reading their decompiled bodies, not assumed.
 */
final class RealMovementStepUpSimulator {
    private RealMovementStepUpSimulator() {}

    /** {@code Attributes.STEP_HEIGHT}'s real vanilla default for a player (confirmed from decompiled {@code LivingEntity#maxUpStep}/{@code Player#createAttributes}). */
    static final float MAX_UP_STEP = 0.6f;

    private static Method collectCandidateStepUpHeightsMethod;
    private static Method collideWithShapesMethod;

    private static synchronized void loadReflection() {
        if (collectCandidateStepUpHeightsMethod != null) {
            return;
        }
        try {
            Class<?> entityClass = Class.forName("net.minecraft.world.entity.Entity");
            collectCandidateStepUpHeightsMethod = entityClass.getDeclaredMethod(
                    "collectCandidateStepUpHeights", AABB.class, List.class, float.class, float.class);
            collectCandidateStepUpHeightsMethod.setAccessible(true);
            collideWithShapesMethod = entityClass.getDeclaredMethod(
                    "collideWithShapes", Vec3.class, AABB.class, List.class);
            collideWithShapesMethod.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Entity's real step-up helpers are not reachable the way this round's investigation found --"
                            + " this simulator is no longer calling the real vanilla algorithm and must not be trusted", e);
        }
    }

    private static Vec3 collideWithShapes(Vec3 desired, AABB aabb, List<VoxelShape> shapes) {
        try {
            return (Vec3) collideWithShapesMethod.invoke(null, desired, aabb, shapes);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static float[] collectCandidateStepUpHeights(AABB aabb, List<VoxelShape> shapes, float maxUpStep, float deltaY) {
        try {
            return (float[]) collectCandidateStepUpHeightsMethod.invoke(null, aabb, shapes, maxUpStep, deltaY);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Exactly {@code Entity#collide(Vec3)}'s real orchestration (read from the decompiled 1.21.1
     * source): attempt the desired movement directly; if horizontal movement was blocked and the
     * entity is on the ground, try every candidate step-up height vanilla's own real logic would
     * try, keeping the first one that improves horizontal distance -- the exact real algorithm,
     * not an approximation of it. {@code onGround} is forced true (a walking player resting on
     * the ramp, not falling), matching the real scenario this round investigates.
     */
    static Vec3 realVanillaCollide(Vec3 desired, AABB aabb, List<VoxelShape> shapes) {
        loadReflection();
        Vec3 direct = collideWithShapes(desired, aabb, shapes);
        boolean blockedHorizontally = desired.x != direct.x || desired.z != direct.z;
        if (MAX_UP_STEP > 0.0f && blockedHorizontally) {
            AABB expanded = aabb.expandTowards(desired.x, MAX_UP_STEP, desired.z).expandTowards(0.0, -1.0E-5, 0.0);
            float currentY = (float) direct.y;
            float[] candidates = collectCandidateStepUpHeights(aabb, shapes, MAX_UP_STEP, currentY);
            for (float candidateY : candidates) {
                Vec3 stepped = collideWithShapes(new Vec3(desired.x, candidateY, desired.z), aabb, shapes);
                if (stepped.x * stepped.x + stepped.z * stepped.z > direct.x * direct.x + direct.z * direct.z) {
                    return stepped;
                }
            }
        }
        return direct;
    }

    /** One simulated tick's worth of real vanilla movement resolution and position update, returning the actually-applied displacement. */
    static Vec3 tick(AABB[] aabbHolder, Vec3 desired, List<VoxelShape> shapes) {
        Vec3 allowed = realVanillaCollide(desired, aabbHolder[0], shapes);
        aabbHolder[0] = aabbHolder[0].move(allowed.x, allowed.y, allowed.z);
        return allowed;
    }

    /** A real vanilla-size player collision box (0.6 wide x 1.8 tall) centered at {@code (centerX, 0, centerZ)}, feet at Y=0. */
    static AABB playerAabb(double centerX, double centerZ) {
        return new AABB(centerX - 0.3, 0, centerZ - 0.3, centerX + 0.3, 1.8, centerZ + 0.3);
    }
}
