bump: patch

### Fixed
- A shared corner now resolves with a strict precedence rule instead of a plain average of
  whichever same-material neighbors happened to be eligible: a solid, non-empty, non-layered
  block at the corner overrides it to full height for every touching layered block (even when
  another touching cell is empty); otherwise an empty (air) neighbor overrides it to zero height;
  otherwise the corner is the exact equal-weight arithmetic mean of every touching layered
  block's height, regardless of material (any `LayeredBlock` instance now participates, not only
  an exact match of the center cell's own registered block).
- That mean is now the exact value (not rounded to the nearest sixteenth), computed identically
  regardless of which of the touching cells resolves it, so collision and render always agree on
  one real shared world-space height.
- A cell's sloped cap face (top for floor-anchored, underside for ceiling-anchored) is now drawn
  as an eight-triangle fan around a center vertex at the cell's own original, unadjusted height,
  through the four resolved outer corners and the edge midpoints between them, instead of a
  single two-triangle quad across the four corners alone.
- The collision shape now samples that same eight-triangle fan surface (a grid of boxes, each
  sampled at its own footprint center) instead of the old four-quadrant-box approximation, which
  only tracked the four resolved corners and had drifted from what the fan now renders.
