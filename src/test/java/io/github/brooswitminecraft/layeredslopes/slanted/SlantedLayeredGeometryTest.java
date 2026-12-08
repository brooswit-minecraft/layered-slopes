package io.github.brooswitminecraft.layeredslopes.slanted;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.github.brooswitminecraft.layeredslopes.slanted.SlantedLayeredGeometry.Corner;
import io.github.brooswitminecraft.layeredslopes.slanted.SlantedLayeredGeometry.Diagonal;

/**
 * MINECRAFT-621 review finding on PR #5: the model-building code must pick the SAME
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

    @Test
    void resolvedCornersOverloadsAgreeWithThePlainIntOverloads() {
        CornerHeights.ResolvedCorners corners = new CornerHeights.ResolvedCorners(4, 10, 12, 2);
        assertEquals(SlantedLayeredGeometry.chooseDiagonal(4, 10, 12, 2), SlantedLayeredGeometry.chooseDiagonal(corners));
        assertArrayEquals(SlantedLayeredGeometry.clockwiseVertexOrder(4, 10, 12, 2),
                SlantedLayeredGeometry.clockwiseVertexOrder(corners));
        assertEquals(SlantedLayeredGeometry.heightOf(Corner.SW, 4, 10, 12, 2),
                SlantedLayeredGeometry.heightOf(Corner.SW, corners));
    }
}
