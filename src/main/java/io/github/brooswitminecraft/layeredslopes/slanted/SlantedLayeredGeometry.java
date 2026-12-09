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

    /**
     * The eight perimeter points of the cap fan (see {@code SlantedLayeredBakedModel#capQuads}'s
     * own doc for the topology this mirrors exactly): the four resolved outer corners and the
     * four arithmetic-mean edge midpoints between them, as {@code {x, z, height}} triples in a
     * fixed compass-ish order (SW, Smid, SE, Emid, NE, Nmid, NW, Wmid). Package-visible so {@link
     * #heightAt} and MINECRAFT-626 round 3's collision decomposition (which must sample the exact
     * same surface the render fan draws, never a separately-derived approximation) both walk the
     * identical eight points -- this is the SINGLE place that geometry is defined.
     */
    static double[][] fanPerimeter(double nw, double ne, double sw, double se) {
        return new double[][] {
            {0, 1, sw}, {0.5, 1, (sw + se) / 2}, {1, 1, se}, {1, 0.5, (se + ne) / 2},
            {1, 0, ne}, {0.5, 0, (ne + nw) / 2}, {0, 0, nw}, {0, 0.5, (nw + sw) / 2},
        };
    }

    /**
     * The exact cap-fan surface height at an arbitrary point {@code (x, z)} within the cell's
     * {@code [0,1]x[0,1]} footprint -- the SAME eight-triangle umbrella fan {@code
     * SlantedLayeredBakedModel#capQuads} renders (center at {@code ownHeight}, through the eight
     * {@link #fanPerimeter} points), evaluated by finding which of the eight {@code (center,
     * perimeter[i], perimeter[i+1])} triangles contains the point and barycentrically
     * interpolating that triangle's three vertex heights. MINECRAFT-626 round 3 (Wroosbit review
     * on PR #10): this is the single source of truth BOTH the render fan's own (already-exact,
     * since a flat-shaded triangle's interior is linearly interpolated by the GPU, which is
     * exactly what barycentric interpolation computes) surface and the collision shape's box
     * decomposition must agree with -- collision sampling this exact function at its box
     * reference points is what makes the two actually the same surface, not two independently
     * -derived approximations that happen to be close.
     */
    public static double heightAt(double x, double z, double nw, double ne, double sw, double se, double ownHeight) {
        double[][] perimeter = fanPerimeter(nw, ne, sw, se);
        double cx = 0.5;
        double cz = 0.5;
        for (int i = 0; i < perimeter.length; i++) {
            double[] a = perimeter[i];
            double[] b = perimeter[(i + 1) % perimeter.length];
            double[] weights = barycentricWeights(x, z, cx, cz, a[0], a[1], b[0], b[1]);
            double eps = -1e-9;
            if (weights[0] >= eps && weights[1] >= eps && weights[2] >= eps) {
                return weights[0] * ownHeight + weights[1] * a[2] + weights[2] * b[2];
            }
        }
        // (x, z) outside [0,1]x[0,1] (a caller bug, not a real cell position) -- fall back to the
        // cell's own flat height rather than returning a nonsensical extrapolation.
        return ownHeight;
    }

    /** Barycentric weights of point {@code (px,pz)} against triangle {@code (ax,az),(bx,bz),(cx,cz)}, in that order. */
    private static double[] barycentricWeights(double px, double pz, double ax, double az,
            double bx, double bz, double cx, double cz) {
        double denom = (bx - ax) * (cz - az) - (cx - ax) * (bz - az);
        double wB = ((px - ax) * (cz - az) - (cx - ax) * (pz - az)) / denom;
        double wC = ((bx - ax) * (pz - az) - (px - ax) * (bz - az)) / denom;
        double wA = 1 - wB - wC;
        return new double[] {wA, wB, wC};
    }
}
