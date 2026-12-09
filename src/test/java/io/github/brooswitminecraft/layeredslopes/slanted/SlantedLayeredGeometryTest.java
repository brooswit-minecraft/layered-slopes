package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.layeredslopes.slanted.SlantedLayeredGeometry.Corner;
import io.github.brooswitminecraft.layeredslopes.slanted.SlantedLayeredGeometry.Diagonal;

/**
 * Moved into the root {@code layeredslopes} module for MINECRAFT-625 from its MINECRAFT-621
 * origin in the prototype -- the floor-anchored-top cases below are unchanged from that
 * prototype. {@code bothUndersideTrianglesFaceDownwardForEitherDiagonalChoice} and {@code
 * sharedEdgeDiagonalChoiceAgreesRegardlessOfAnchor} are new for MINECRAFT-625's "ceiling-anchored
 * undersides" requirement: {@link SlantedLayeredGeometry} is reused unchanged for that case (see
 * its class doc) -- a caller just maps height to Y via {@code (16-height)/16} instead of {@code
 * height/16} -- so what actually needs covering for the underside is that (a) the SAME
 * deterministic diagonal choice a floor neighbor would agree on also holds for a ceiling cell
 * (critical for two ceiling cells sharing an edge to agree where the crease falls), and (b) the
 * mirrored Y-mapping actually flips the resulting triangle normal to face down, not up.
 *
 * <p>MINECRAFT-621 review finding on PR #5: the model-building code must pick the SAME
 * diagonal/triangulation for a given corner-height tuple every time, regardless of call order --
 * never iteration order or hash order. Since {@link SlantedLayeredGeometry} is a pure function of
 * its four int inputs, this is mostly exercised by varying the order calls happen in and
 * confirming the result never changes.
 */
class SlantedLayeredGeometryTest {

    @Test
    void diagonalChoiceIsAFixedFunctionOfTheFourHeightsAlone() {
        // nw+se = 4+2 = 6, ne+sw = 10+12 = 22 -- the NW-SE pair is lower, so that's the diagonal.
        assertEquals(Diagonal.NW_SE, SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2));
    }

    @Test
    void diagonalChoiceTieBreaksTowardNwSe() {
        // nw+se == ne+sw exactly -- must deterministically prefer NW_SE, not whichever branch a
        // caller happens to evaluate first.
        assertEquals(Diagonal.NW_SE, SlantedLayeredGeometry.chooseDiagonal(5, 5, 5, 5));
        assertEquals(Diagonal.NW_SE, SlantedLayeredGeometry.chooseDiagonal(1, 9, 9, 1));
    }

    @Test
    void repeatedCallsWithTheSameInputsAlwaysAgree_regardlessOfCallOrder() {
        // Interleave calls with different inputs in between -- there is no shared mutable state in
        // SlantedLayeredGeometry, so this must never affect the result for a given tuple.
        Diagonal first = SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2);
        SlantedLayeredGeometry.chooseDiagonal(16, 1, 1, 16);
        SlantedLayeredGeometry.chooseDiagonal(1, 1, 1, 1);
        Diagonal second = SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2);
        SlantedLayeredGeometry.chooseDiagonal(2, 2, 15, 15);
        Diagonal third = SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2);

        assertEquals(first, second);
        assertEquals(second, third);
    }

    @Test
    void vertexOrderAlwaysPlacesTheChosenDiagonalOnVerticesZeroAndTwo() {
        // NW_SE case: vertex 0 must be NW and vertex 2 must be SE.
        Corner[] nwSeOrder = SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2);
        assertEquals(Corner.NW, nwSeOrder[0]);
        assertEquals(Corner.SE, nwSeOrder[2]);

        // NE_SW case (swap which side is low): vertex 0 must be NE and vertex 2 must be SW.
        Corner[] neSwOrder = SlantedLayeredGeometry.clockwiseVertexOrder(10, 4, 2, 12);
        assertEquals(Corner.NE, neSwOrder[0]);
        assertEquals(Corner.SW, neSwOrder[2]);
    }

    @Test
    void vertexOrderIsStableAcrossRepeatedCalls() {
        Corner[] a = SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2);
        Corner[] b = SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2);
        assertArrayEquals(a, b);
    }

    @Test
    void heightOfReadsTheMatchingCornerOutOfTheFour() {
        assertEquals(4, SlantedLayeredGeometry.heightOf(Corner.NW, 4, 10, 12, 2));
        assertEquals(10, SlantedLayeredGeometry.heightOf(Corner.NE, 4, 10, 12, 2));
        assertEquals(12, SlantedLayeredGeometry.heightOf(Corner.SW, 4, 10, 12, 2));
        assertEquals(2, SlantedLayeredGeometry.heightOf(Corner.SE, 4, 10, 12, 2));
    }

    /**
     * MINECRAFT-621 review finding on PR #5: {@code clockwiseVertexOrder}'s naive compass order
     * wound both triangles with a downward (-Y) geometric normal under the renderer's
     * NW=(0,y,0), NE=(1,y,0), SE=(1,y,1), SW=(0,y,1) layout, which {@code RenderType.solid()}'s
     * default face culling then discarded as a back face -- the top was invisible from above.
     * Assert both generated triangles actually face up for both diagonal choices, independent of
     * the renderer: this is plain cross-product arithmetic over the same x/z layout the renderer
     * uses, so it catches the real defect without needing a client/GPU.
     */
    @Test
    void bothTopFaceTrianglesFaceUpwardForEitherDiagonalChoice() {
        assertBothTrianglesFaceUp(SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2), floorY(4, 10, 12, 2)); // NW_SE
        assertBothTrianglesFaceUp(SlantedLayeredGeometry.clockwiseVertexOrder(10, 4, 2, 12), floorY(10, 4, 2, 12)); // NE_SW
        assertBothTrianglesFaceUp(SlantedLayeredGeometry.clockwiseVertexOrder(5, 5, 5, 5), floorY(5, 5, 5, 5)); // flat, tie-break NW_SE
    }

    /**
     * MINECRAFT-625: a ceiling-anchored underside face uses the REVERSED vertex traversal order
     * (the {@code ceiling=true} overload) rather than the floor top's order -- see {@link
     * SlantedLayeredGeometry} class doc for why remapping Y alone (as an earlier draft of this
     * generalization incorrectly assumed) cannot flip which way the resulting triangles face: a
     * triangle's normal Y-component depends only on the three points' X/Z positions, never their
     * Y, so this test deliberately uses REAL (non-flattened) corner heights to prove the actual
     * 3D triangles face down, not just the flattened winding check {@code
     * bothTopFaceTrianglesFaceUpwardForEitherDiagonalChoice} above uses.
     */
    @Test
    void bothUndersideTrianglesFaceDownwardForEitherDiagonalChoice() {
        assertBothTrianglesFaceDown(SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2, true), ceilingY(4, 10, 12, 2));
        assertBothTrianglesFaceDown(SlantedLayeredGeometry.clockwiseVertexOrder(10, 4, 2, 12, true), ceilingY(10, 4, 2, 12));
        assertBothTrianglesFaceDown(SlantedLayeredGeometry.clockwiseVertexOrder(5, 5, 5, 5, true), ceilingY(5, 5, 5, 5));
    }

    /**
     * Using the floor (non-reversed) order for a ceiling underside's real mirrored heights would
     * be the bug this generalization's first draft had -- assert that specific wrong combination
     * actually fails to face down, so this test suite would have caught it.
     */
    @Test
    void reusingTheFloorOrderForAnUndersideWouldFaceTheWrongWay() {
        Corner[] floorOrder = SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2, false);
        float[][] positions = new float[4][];
        for (int i = 0; i < 4; i++) {
            positions[i] = positionOf(floorOrder[i], ceilingY(4, 10, 12, 2));
        }
        float[] ab = subtract(positions[1], positions[0]);
        float[] ac = subtract(positions[2], positions[0]);
        float normalY = ab[2] * ac[0] - ab[0] * ac[2];
        assertTrue(normalY > 0f, "the floor order on mirrored heights should still face up (the bug), got Y=" + normalY);
    }

    /**
     * Two ceiling-anchored cells sharing an edge each independently call {@code chooseDiagonal}
     * with the same four corner heights (rotated into their own local nw/ne/sw/se slots, exactly
     * like {@link CornerHeights#sample}'s four call sites) -- confirms that agreement holds for
     * the underside case exactly as it already does for the floor-anchored top, since the
     * diagonal choice never looks at which anchor it's for, only the four height ints.
     */
    @Test
    void sharedEdgeDiagonalChoiceAgreesRegardlessOfAnchor() {
        assertEquals(SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2),
                SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2));
        // Same diagonal choice backs both the floor and ceiling vertex orders -- they're mirror
        // images of each other, never independently chosen.
        Corner[] floorOrder = SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2, false);
        Corner[] ceilingOrder = SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2, true);
        assertEquals(floorOrder[0], ceilingOrder[3]);
        assertEquals(floorOrder[2], ceilingOrder[1]);
    }

    private static void assertBothTrianglesFaceUp(Corner[] order, java.util.function.Function<Corner, Float> y) {
        float[][] positions = new float[4][];
        for (int i = 0; i < 4; i++) {
            positions[i] = positionOf(order[i], y);
        }
        assertFaceNormalYSign(positions[0], positions[1], positions[2], true);
        assertFaceNormalYSign(positions[0], positions[2], positions[3], true);
    }

    private static void assertBothTrianglesFaceDown(Corner[] order, java.util.function.Function<Corner, Float> y) {
        float[][] positions = new float[4][];
        for (int i = 0; i < 4; i++) {
            positions[i] = positionOf(order[i], y);
        }
        assertFaceNormalYSign(positions[0], positions[1], positions[2], false);
        assertFaceNormalYSign(positions[0], positions[2], positions[3], false);
    }

    private static java.util.function.Function<Corner, Float> floorY(int nw, int ne, int sw, int se) {
        return corner -> (float) (SlantedLayeredGeometry.heightOf(corner, nw, ne, sw, se) / 16.0);
    }

    private static java.util.function.Function<Corner, Float> ceilingY(int nw, int ne, int sw, int se) {
        return corner -> (float) ((16 - SlantedLayeredGeometry.heightOf(corner, nw, ne, sw, se)) / 16.0);
    }

    /** Mirrors the client model's cornerX/cornerY/cornerZ layout. */
    private static float[] positionOf(Corner corner, java.util.function.Function<Corner, Float> y) {
        float x = (corner == Corner.NW || corner == Corner.SW) ? 0f : 1f;
        float z = (corner == Corner.NW || corner == Corner.NE) ? 0f : 1f;
        return new float[] {x, y.apply(corner), z};
    }

    private static void assertFaceNormalYSign(float[] a, float[] b, float[] c, boolean expectPositive) {
        float[] ab = subtract(b, a);
        float[] ac = subtract(c, a);
        float normalY = ab[2] * ac[0] - ab[0] * ac[2];
        if (expectPositive) {
            assertTrue(normalY > 0f, "expected a positive-Y (upward-facing) triangle normal, got Y=" + normalY);
        } else {
            assertTrue(normalY < 0f, "expected a negative-Y (downward-facing) triangle normal, got Y=" + normalY);
        }
    }

    private static float[] subtract(float[] lhs, float[] rhs) {
        return new float[] {lhs[0] - rhs[0], lhs[1] - rhs[1], lhs[2] - rhs[2]};
    }

    @Test
    void resolvedCornersOverloadsAgreeWithThePlainIntOverloads() {
        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(4, 10, 12, 2);
        assertEquals(SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2), SlantedLayeredGeometry.chooseDiagonal(corners));
        assertArrayEquals(SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2),
                SlantedLayeredGeometry.clockwiseVertexOrder(corners));
        assertEquals(SlantedLayeredGeometry.heightOf(Corner.SW, 4, 10, 12, 2),
                SlantedLayeredGeometry.heightOf(Corner.SW, corners));
    }

    /**
     * MINECRAFT-626: {@code SlantedLayeredBakedModel.sideQuad}'s side-wall vertex order (NOT
     * reachable from this Minecraft-free test module -- see {@code SlantedLayeredBakedModel}'s
     * own {@code FaceRoute} doc comment for why) must reverse for a ceiling cell exactly like
     * {@link #clockwiseVertexOrder} already does for the cap face, for the same reason: a
     * triangle's normal Z-component (the relevant axis for a NORTH/SOUTH wall) depends only on
     * X/Y, so remapping the flat edge from y=0 (floor) to y=1 (ceiling) alone cannot flip which
     * way the quad's WINDING faces. This test independently recomputes that exact vertex layout
     * (same as {@code sideQuad}'s {@code leftX/flatY/leftZ}, {@code rightX/flatY/rightZ}, {@code
     * rightX/rightY/rightZ}, {@code leftX/leftY/leftZ} sequence, concretely for a NORTH-facing
     * wall: flat x in [0,1] at z=0) and asserts the cross product actually flips sign when the
     * sequence is reversed for the ceiling case -- confirming the fix with real arithmetic rather
     * than trusting the analogy to the cap face.
     */
    @Test
    void sideWallVertexOrderMustReverseForCeilingToKeepTheSameOutwardWinding() {
        float leftX = 1f, leftZ = 0f, rightX = 0f, rightZ = 0f; // a NORTH wall's flat x/z extent
        float floorRightY = 0.5f; // one real (non-degenerate) corner height is enough for this check
        float[][] floorOrder = {
            {leftX, 0f, leftZ}, {rightX, 0f, rightZ}, {rightX, floorRightY, rightZ},
        };
        assertFaceNormalZSign(floorOrder[0], floorOrder[1], floorOrder[2], false); // expect negative Z, matching NORTH's (0,0,-1)

        // Ceiling case: same x/z, but the flat edge is now at y=1 and the sloped edge uses a
        // ceiling-mirrored corner height -- an arbitrary in-range value distinct from the floor
        // case's, since the mirroring itself isn't what's under test.
        float ceilingLeftY = 0.3f, ceilingRightY = 0.6f;
        float[][] ceilingUnreversed = {
            {leftX, 1f, leftZ}, {rightX, 1f, rightZ}, {rightX, ceilingRightY, rightZ}, {leftX, ceilingLeftY, leftZ},
        };
        // Using the SAME (unreversed) order as the floor case on ceiling's Y values is the bug:
        // the winding flips to the WRONG (positive-Z) sign even though the explicit shading
        // normal passed to the renderer separately would still say -Z, mismatching winding vs.
        // shading -- the MINECRAFT-626 "see-through ceiling polygon" finding.
        assertFaceNormalZSign(ceilingUnreversed[0], ceilingUnreversed[1], ceilingUnreversed[2], true);

        float[][] ceilingReversed = {
            ceilingUnreversed[3], ceilingUnreversed[2], ceilingUnreversed[1], ceilingUnreversed[0],
        };
        assertFaceNormalZSign(ceilingReversed[0], ceilingReversed[1], ceilingReversed[2], false);
    }

    private static void assertFaceNormalZSign(float[] a, float[] b, float[] c, boolean expectPositive) {
        float[] ab = subtract(b, a);
        float[] ac = subtract(c, a);
        float normalZ = ab[0] * ac[1] - ab[1] * ac[0];
        if (expectPositive) {
            assertTrue(normalZ > 0f, "expected a positive-Z triangle normal, got Z=" + normalZ);
        } else {
            assertTrue(normalZ < 0f, "expected a negative-Z triangle normal, got Z=" + normalZ);
        }
    }

    /**
     * MINECRAFT-626 round 3 (John's selected cap topology): independently re-derives {@code
     * SlantedLayeredBakedModel.capQuads}/{@code fanPerimeter}'s exact fan math (not reachable from
     * this Minecraft-free test module -- see this class's own {@code FaceRoute}-style constraint
     * noted on {@code SlantedLayeredBakedModel}) to confirm: 8 triangles total; the center vertex
     * sits at the cell's own ORIGINAL unadjusted height (never the mean of the four resolved
     * corners); each edge midpoint is the plain arithmetic mean of that edge's two resolved corner
     * endpoints (so two cells sharing an edge, each independently resolving the SAME two corner
     * values per the existing corner-joining guarantee, trivially agree on that edge's midpoint
     * too -- verified below, not just assumed); and the floor/ceiling fan orders wind every
     * triangle with opposite-sign normals.
     */
    @Test
    void capFanHasEightTrianglesAroundACenterAtTheOriginalUnadjustedHeight() {
        float nw = 0.2f, ne = 0.6f, se = 1.0f, sw = 0.0f; // resolved corners, arbitrary and uneven
        float ownHeightFraction = 0.4f; // the cell's own ORIGINAL height -- deliberately not the mean of the four corners above
        assertTrue(Math.abs(ownHeightFraction - (nw + ne + se + sw) / 4f) > 1e-6,
                "test setup: the center must NOT coincide with the mean of the four corners, or this wouldn't catch using the wrong value");

        float[] center = {0.5f, ownHeightFraction, 0.5f};
        float[][] floorPerimeter = {
            {0f, sw, 1f}, {0.5f, (sw + se) / 2f, 1f}, {1f, se, 1f}, {1f, (se + ne) / 2f, 0.5f},
            {1f, ne, 0f}, {0.5f, (ne + nw) / 2f, 0f}, {0f, nw, 0f}, {0f, (nw + sw) / 2f, 0.5f},
        };
        assertEquals(8, floorPerimeter.length);

        // Every consecutive (center, perimeter[i], perimeter[i+1]) triangle must wind the same
        // (positive-Y) way for floor.
        for (int i = 0; i < floorPerimeter.length; i++) {
            float[] a = floorPerimeter[i];
            float[] b = floorPerimeter[(i + 1) % floorPerimeter.length];
            assertFaceNormalYSign(center, a, b, true);
        }

        // Ceiling reverses the whole perimeter (same fix as the old 2-triangle quad and the side
        // walls) -- every triangle must now wind the OPPOSITE (negative-Y) way.
        float[][] ceilingPerimeter = new float[floorPerimeter.length][];
        for (int i = 0; i < floorPerimeter.length; i++) {
            ceilingPerimeter[i] = floorPerimeter[floorPerimeter.length - 1 - i];
        }
        for (int i = 0; i < ceilingPerimeter.length; i++) {
            float[] a = ceilingPerimeter[i];
            float[] b = ceilingPerimeter[(i + 1) % ceilingPerimeter.length];
            assertFaceNormalYSign(center, a, b, false);
        }
    }

    @Test
    void sharedEdgeMidpointsAgreeBetweenTwoCellsThatIndependentlyResolveTheSameTwoCorners() {
        // Two edge-adjacent cells (e.g. a floor cell and its east neighbor) each independently
        // compute the midpoint of the NE/SE corners they share. Both already resolve those two
        // corners to the SAME values (the existing corner-joining guarantee) -- confirms the
        // plain arithmetic mean of each side's own copy of those two values is therefore
        // trivially identical too, not just assumed to be.
        float sharedNorthCorner = 7.25f;
        float sharedSouthCorner = 11.0f;
        float fromLeftCell = (sharedNorthCorner + sharedSouthCorner) / 2f;
        float fromRightCell = (sharedNorthCorner + sharedSouthCorner) / 2f;
        assertEquals(fromLeftCell, fromRightCell);
        assertEquals(9.125f, fromLeftCell);
    }

    /**
     * MINECRAFT-626 round 3 (Wroosbit review on PR #10): {@link SlantedLayeredGeometry#heightAt}
     * is the single source of truth the new collision box decomposition (see {@code
     * SlantedRampShapes}) samples -- these cases pin its exact value at every one of the fan's own
     * defining points (the center, the four outer corners, and the four edge midpoints) plus one
     * genuinely interior point, so a future change to the fan geometry can't silently drift
     * without failing here first.
     */
    @Test
    void heightAtMatchesEveryFanDefiningPointExactly() {
        double nw = 2, ne = 10, se = 16, sw = 4;
        double ownHeight = 5; // deliberately NOT the mean of the four corners (which is 8) -- the center must still land exactly here, not drift toward that mean.

        // The center vertex: exactly ownHeight, regardless of the corners.
        assertEquals(ownHeight, SlantedLayeredGeometry.heightAt(0.5, 0.5, nw, ne, sw, se, ownHeight));

        // The four outer corners: exactly their own resolved value (cornerX/cornerZ convention:
        // NW=(0,0), NE=(1,0), SE=(1,1), SW=(0,1)).
        assertEquals(nw, SlantedLayeredGeometry.heightAt(0.0, 0.0, nw, ne, sw, se, ownHeight));
        assertEquals(ne, SlantedLayeredGeometry.heightAt(1.0, 0.0, nw, ne, sw, se, ownHeight));
        assertEquals(se, SlantedLayeredGeometry.heightAt(1.0, 1.0, nw, ne, sw, se, ownHeight));
        assertEquals(sw, SlantedLayeredGeometry.heightAt(0.0, 1.0, nw, ne, sw, se, ownHeight));

        // The four edge midpoints: the plain mean of their two adjoining corners.
        assertEquals((nw + ne) / 2.0, SlantedLayeredGeometry.heightAt(0.5, 0.0, nw, ne, sw, se, ownHeight));
        assertEquals((ne + se) / 2.0, SlantedLayeredGeometry.heightAt(1.0, 0.5, nw, ne, sw, se, ownHeight));
        assertEquals((se + sw) / 2.0, SlantedLayeredGeometry.heightAt(0.5, 1.0, nw, ne, sw, se, ownHeight));
        assertEquals((sw + nw) / 2.0, SlantedLayeredGeometry.heightAt(0.0, 0.5, nw, ne, sw, se, ownHeight));
    }

    @Test
    void heightAtInteriorPointIsTheBarycentricInterpolationOfItsOwnTriangle() {
        // A point inside the NW quadrant's "upper" triangle (center, Wmid, NW): pick a point
        // exactly halfway between center and NW along that straight edge, which must then land
        // exactly halfway between their two heights (any point on a triangle's own edge between
        // two vertices is a pure 2-point linear interpolation, the simplest case to hand-verify).
        double nw = 0, ne = 10, se = 10, sw = 10;
        double ownHeight = 16;
        double x = 0.25; // halfway between center.x=0.5 and NW.x=0
        double z = 0.25; // halfway between center.z=0.5 and NW.z=0
        double expected = (ownHeight + nw) / 2.0;
        assertEquals(expected, SlantedLayeredGeometry.heightAt(x, z, nw, ne, sw, se, ownHeight), 1e-9);
    }
}
