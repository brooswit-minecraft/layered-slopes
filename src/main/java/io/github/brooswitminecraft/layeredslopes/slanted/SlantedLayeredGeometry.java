package io.github.brooswitminecraft.layeredslopes.slanted;

/**
 * Pure arithmetic for turning one cell's four resolved corner heights (see
 * {@link CornerHeights.ResolvedCorners}) into a deterministic triangulated face, free of
 * Minecraft/rendering types so it can be unit tested without bootstrapping the game or a renderer
 * -- same reason {@link SharedCornerMath} is kept Minecraft-free.
 *
 * <p>Moved into the root {@code layeredslopes} module for MINECRAFT-625 from its MINECRAFT-621
 * origin in the {@code slanted-layered-slopes-prototype} companion subproject, and generalized
 * there to also cover the ceiling-anchored underside face: {@link #clockwiseVertexOrder} now
 * takes whether the caller is building a floor-anchored top face or a ceiling-anchored underside
 * face.
 *
 * <p><b>Why the underside needs its own vertex order, not just a different Y-mapping:</b> the
 * geometric normal's Y-component for a triangle (a,b,c) is {@code (b.z-a.z)*(c.x-a.x) -
 * (b.x-a.x)*(c.z-a.z)} -- note this depends ONLY on the three points' X/Z (horizontal) positions,
 * never their Y (height) coordinate. So simply mapping height to a different Y value (e.g.
 * {@code (16-height)/16} for a hanging underside instead of {@code height/16} for a floor top)
 * can NOT, by itself, flip which way a quad built from the SAME vertex order faces -- confirmed by
 * a first draft of this generalization that assumed otherwise and was caught by {@code
 * SlantedLayeredGeometryTest} actually computing the cross product instead of asserting the
 * assumption. The correct fix (the standard one for a planar polygon) is to reverse the vertex
 * traversal order itself for the underside, which does flip the normal, independent of whatever Y
 * values the caller plugs in afterward.
 *
 * <p>A quad whose four corners move independently is not planar in general,
 * so its face must be split into two triangles along one of its two
 * diagonals (NW-SE or NE-SW). Which diagonal is used MUST be a fixed,
 * deterministic function of the four heights alone -- never iteration
 * order, hash order, or which neighbor happened to trigger the rebuild --
 * so that two adjacent cells, each rendering their own half of a shared
 * edge from their own call to {@link CornerHeights#sample}, always agree
 * pixel-for-pixel on where that edge's crease falls. See MINECRAFT-621
 * review finding on PR #5 ("deterministic triangulation for nonplanar
 * faces").
 *
 * <p>The rule: split along whichever diagonal connects the pair of corners
 * with the smaller combined height (ties resolved toward NW-SE). This
 * tracks the lower terrain, matching the ticket's "split from the corner
 * with the lower combined height" guidance, and is a pure function of the
 * four inputs -- commutative addition and a fixed tie-break make it
 * independent of call order or which corner a caller happens to ask about
 * first.
 */
public final class SlantedLayeredGeometry {
    private SlantedLayeredGeometry() {}

    public enum Diagonal { NW_SE, NE_SW }

    /** The four corners of a cell's top face, in a fixed compass order. */
    public enum Corner { NW, NE, SE, SW }

    /** Which diagonal a quad with these four corner heights must always split along. */
    public static Diagonal chooseDiagonal(double nw, double ne, double sw, double se) {
        return (nw + se) <= (ne + sw) ? Diagonal.NW_SE : Diagonal.NE_SW;
    }

    /** Convenience overload reading directly from the shared resolved-corners record. */
    public static Diagonal chooseDiagonal(CornerHeights.ResolvedCorners corners) {
        return chooseDiagonal(corners.nw(), corners.ne(), corners.sw(), corners.se());
    }

    /**
     * The four corners of the FLOOR-anchored top face's quad, wound so that both triangles
     * ({0,1,2} and {0,2,3}) have a positive-Y geometric normal under the renderer's NW=(0,y,0),
     * NE=(1,y,0), SE=(1,y,1), SW=(0,y,1) layout -- i.e. actually facing up, not {@link
     * Diagonal}'s naive NW→NE→SE→SW compass order, whose geometric winding faces down and gets
     * back-face-culled by {@code RenderType.solid()} (MINECRAFT-621 review finding on PR #5:
     * "top face is back-facing/invisible from above"). Rotated so the chosen diagonal always
     * falls on vertices 0 and 2 of the returned sequence -- the standard trick for choosing a
     * nonplanar quad's triangulation via vertex order alone, since a 4-vertex quad buffer always
     * triangulates as (0,1,2) and (0,2,3).
     *
     * <p>Equivalent to {@code clockwiseVertexOrder(nw, ne, sw, se, false)}.
     */
    public static Corner[] clockwiseVertexOrder(double nw, double ne, double sw, double se) {
        return clockwiseVertexOrder(nw, ne, sw, se, false);
    }

    /**
     * MINECRAFT-625: as {@link #clockwiseVertexOrder(int, int, int, int)}, but when {@code
     * ceiling} is true returns the REVERSED traversal order instead, for a ceiling-anchored
     * underside face -- see class doc for why reversing the order (not just remapping Y) is what
     * actually flips which way the resulting triangles face. {@code chooseDiagonal}'s diagonal
     * choice itself is unaffected by {@code ceiling} (deliberately -- see {@code
     * SlantedLayeredGeometryTest#sharedEdgeDiagonalChoiceAgreesRegardlessOfAnchor}: two
     * ceiling-anchored cells sharing an edge must pick the same crease a floor pair with the same
     * heights would).
     */
    public static Corner[] clockwiseVertexOrder(double nw, double ne, double sw, double se, boolean ceiling) {
        Corner[] floorOrder = chooseDiagonal(nw, ne, sw, se) == Diagonal.NW_SE
                ? new Corner[] {Corner.NW, Corner.SW, Corner.SE, Corner.NE}
                : new Corner[] {Corner.NE, Corner.NW, Corner.SW, Corner.SE};
        if (!ceiling) {
            return floorOrder;
        }
        Corner[] reversed = new Corner[floorOrder.length];
        for (int i = 0; i < floorOrder.length; i++) {
            reversed[i] = floorOrder[floorOrder.length - 1 - i];
        }
        return reversed;
    }

    public static Corner[] clockwiseVertexOrder(CornerHeights.ResolvedCorners corners) {
        return clockwiseVertexOrder(corners.nw(), corners.ne(), corners.sw(), corners.se());
    }

    public static Corner[] clockwiseVertexOrder(CornerHeights.ResolvedCorners corners, boolean ceiling) {
        return clockwiseVertexOrder(corners.nw(), corners.ne(), corners.sw(), corners.se(), ceiling);
    }

    /** This corner's height (sixteenths) out of the four given. */
    public static double heightOf(Corner corner, double nw, double ne, double sw, double se) {
        return switch (corner) {
            case NW -> nw;
            case NE -> ne;
            case SW -> sw;
            case SE -> se;
        };
    }

    public static double heightOf(Corner corner, CornerHeights.ResolvedCorners corners) {
        return heightOf(corner, corners.nw(), corners.ne(), corners.sw(), corners.se());
    }
}
