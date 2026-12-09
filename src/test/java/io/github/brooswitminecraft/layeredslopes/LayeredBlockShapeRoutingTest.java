package io.github.brooswitminecraft.layeredslopes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * MINECRAFT-626 round 8 (Wroosbit review on PR #12 @ cf40457): round 7's structural tests called
 * {@link io.github.brooswitminecraft.layeredslopes.slanted.SlantedRampShapes#lightOcclusionShape}
 * directly -- proving THAT method is cheap, but nothing about whether {@link
 * LayeredBlock#getShape} actually CALLS it rather than the expensive grid builder. A regression
 * that edited {@code getShape}'s body to call {@link
 * io.github.brooswitminecraft.layeredslopes.slanted.SlantedRampShapes#build} instead (recreating
 * the exact lighting hang this whole round fixed) would leave every round 5-7 test green, since
 * none of them exercise {@code getShape} itself.
 *
 * <p>Exercising {@code getShape} itself the obvious way -- construct a real {@code LayeredBlock},
 * a real {@code BlockState}, a {@code BlockGetter} fixture, and call {@code
 * state.getShape(level, pos)} -- was tried first, per this round's review instruction to
 * investigate before falling back. It does not work in a plain unit test: {@code
 * Block.Properties.of()} alone triggers {@code SoundType}/{@code BuiltInRegistries} static init,
 * which throws {@code IllegalArgumentException: Not bootstrapped} unless {@code
 * net.minecraft.server.Bootstrap.bootStrap()} has run first; running THAT in turn throws {@code
 * NullPointerException} from NeoForge's {@code FeatureFlagLoader.loadModdedFlags} because {@code
 * LoadingModList.get()} is null outside an actual FML-loaded mod environment (confirmed by
 * actually running both and reading the resulting stack traces, not assumed) -- constructing a
 * real registered {@code Block} genuinely requires the kind of boot this ticket has repeatedly
 * been told to avoid adding to the no-boot unit test suite.
 *
 * <p>The seam that IS available without any of that: {@code getShape}/{@code getCollisionShape}
 * are ordinary compiled methods, and which OTHER method a compiled method calls is exactly what
 * JVM bytecode's {@code invokestatic}/{@code invokevirtual} instructions record, readable with
 * ASM (already present on this classpath transitively through NeoForge's own tooling -- see
 * {@code build.gradle}'s dependency tree) without ever loading, initializing, or instantiating
 * the class under inspection. This loads {@code LayeredBlock.class}'s raw bytes from the
 * classpath (no classloading, no static initializers run) and walks the {@code getShape}/{@code
 * getCollisionShape} method bodies' own instructions, asserting which {@code SlantedRampShapes}
 * methods each ACTUALLY invokes -- the literal "does getShape's real compiled body call the
 * cheap path or the expensive one" question, decided deterministically from the real class file
 * this build produces, not a reimplementation and not an indirect proxy. Neither {@code
 * GravityLayeredBlock} nor {@code LayeredGrassBlock} override either method (confirmed by
 * inspection), so checking {@code LayeredBlock} alone covers all three real block types.
 */
class LayeredBlockShapeRoutingTest {

    private static final String SLANTED_RAMP_SHAPES = "io/github/brooswitminecraft/layeredslopes/slanted/SlantedRampShapes";

    private record MethodCalls(Set<String> calledMethods) {
    }

    private static MethodCalls callsMadeBy(String methodName) throws IOException {
        String resourcePath = "io/github/brooswitminecraft/layeredslopes/LayeredBlock.class";
        Set<String> calls = new HashSet<>();
        try (InputStream in = LayeredBlockShapeRoutingTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertTrue(in != null, "could not locate compiled " + resourcePath + " on the test classpath");
            ClassReader reader = new ClassReader(in);
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!name.equals(methodName)) {
                        return null;
                    }
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String invokedName, String invokedDescriptor, boolean isInterface) {
                            calls.add(owner + "." + invokedName);
                        }
                    };
                }
            }, 0);
        }
        assertTrue(calls.stream().anyMatch(c -> c.startsWith(SLANTED_RAMP_SHAPES + ".")),
                methodName + " was not found, or calls nothing in SlantedRampShapes -- "
                        + "either the method was renamed or this test's assumptions are stale");
        return new MethodCalls(calls);
    }

    /**
     * The actual production routing: {@link LayeredBlock#getShape}'s compiled body must invoke
     * {@code SlantedRampShapes.lightOcclusionShape} and must NOT invoke {@code
     * SlantedRampShapes.build} -- this is the exact regression Wroosbit's review warned a direct
     * call to {@code lightOcclusionShape} alone cannot catch.
     */
    @Test
    void getShapeCallsTheCheapLightOcclusionPathNotTheGridBuilder() throws IOException {
        MethodCalls calls = callsMadeBy("getShape");
        assertTrue(calls.calledMethods().contains(SLANTED_RAMP_SHAPES + ".lightOcclusionShape"),
                "LayeredBlock.getShape must call SlantedRampShapes.lightOcclusionShape; actual calls: "
                        + calls.calledMethods());
        assertFalse(calls.calledMethods().contains(SLANTED_RAMP_SHAPES + ".build"),
                "LayeredBlock.getShape must NOT call SlantedRampShapes.build -- that is the grid"
                        + " construction path this whole round removed from the lighting query to"
                        + " fix the real-world join hang; actual calls: " + calls.calledMethods());
    }

    /**
     * The mirror image, kept for the same reason round 7 kept a separate collision budget: a
     * future edit that accidentally routed {@code getCollisionShape} through the cheap O(1)
     * lighting approximation would silently reintroduce the round-3 "render and actual entity
     * collision must agree" violation, losing fan accuracy for real physics with no test noticing.
     */
    @Test
    void getCollisionShapeCallsTheFanAccurateGridBuilderNotTheCheapLightOcclusionPath() throws IOException {
        MethodCalls calls = callsMadeBy("getCollisionShape");
        assertTrue(calls.calledMethods().contains(SLANTED_RAMP_SHAPES + ".build"),
                "LayeredBlock.getCollisionShape must call SlantedRampShapes.build; actual calls: "
                        + calls.calledMethods());
        assertFalse(calls.calledMethods().contains(SLANTED_RAMP_SHAPES + ".lightOcclusionShape"),
                "LayeredBlock.getCollisionShape must NOT call SlantedRampShapes.lightOcclusionShape"
                        + " -- actual entity collision needs the fan-accurate grid, not the cheap"
                        + " O(1) approximation; actual calls: " + calls.calledMethods());
    }
}
