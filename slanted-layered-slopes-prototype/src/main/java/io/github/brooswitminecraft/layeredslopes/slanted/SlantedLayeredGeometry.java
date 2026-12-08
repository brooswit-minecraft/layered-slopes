package io.github.brooswitminecraft.layeredslopes.slanted;

/**
 * Pure arithmetic for turning one cell's four resolved corner heights (see
 * {@link CornerHeights.ResolvedCorners}) into a deterministic triangulated
 * top face, free of Minecraft/rendering types so it can be unit tested
 * without bootstrapping the game or a renderer -- same reason
 * {@link SharedCornerMath} is kept Minecraft-free.
 *
 * <p>A quad whose four corners move independently is not planar in general,
 * so its top face must be split into two triangles along one of its two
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
    public static Diagonal chooseDiagonal(int nw, int ne, int sw, int se) {
        return (nw + se) <= (ne + sw) ? Diagonal.NW_SE : Diagonal.NE_SW;
    }

    /** Convenience overload reading directly from the shared resolved-corners record. */
    public static Diagonal chooseDiagonal(CornerHeights.ResolvedCorners corners) {
        return chooseDiagonal(corners.nw(), corners.ne(), corners.sw(), corners.se());
    }

    /**
     * The four corners of the top face's quad, wound so that both triangles ({0,1,2} and
     * {0,2,3}) have a positive-Y geometric normal under the renderer's NW=(0,y,0), NE=(1,y,0),
     * SE=(1,y,1), SW=(0,y,1) layout -- i.e. actually facing up, not {@link Diagonal}'s naive
     * NW→NE→SE→SW compass order, whose geometric winding faces down and gets back-face-culled by
     * {@code RenderType.solid()} (MINECRAFT-621 review finding on PR #5: "top face is
     * back-facing/invisible from above"). Rotated so the chosen diagonal always falls on vertices
     * 0 and 2 of the returned sequence -- the standard trick for choosing a nonplanar quad's
     * triangulation via vertex order alone, since a 4-vertex quad buffer always triangulates as
     * (0,1,2) and (0,2,3).
     */
    public static Corner[] clockwiseVertexOrder(int nw, int ne, int sw, int se) {
        return chooseDiagonal(nw, ne, sw, se) == Diagonal.NW_SE
                ? new Corner[] {Corner.NW, Corner.SW, Corner.SE, Corner.NE}
                : new Corner[] {Corner.NE, Corner.NW, Corner.SW, Corner.SE};
    }

    public static Corner[] clockwiseVertexOrder(CornerHeights.ResolvedCorners corners) {
        return clockwiseVertexOrder(corners.nw(), corners.ne(), corners.sw(), corners.se());
    }

    /** This corner's height (sixteenths) out of the four given. */
    public static int heightOf(Corner corner, int nw, int ne, int sw, int se) {
        return switch (corner) {
            case NW -> nw;
            case NE -> ne;
            case SW -> sw;
            case SE -> se;
        };
    }

    public static int heightOf(Corner corner, CornerHeights.ResolvedCorners corners) {
        return heightOf(corner, corners.nw(), corners.ne(), corners.sw(), corners.se());
    }
}
