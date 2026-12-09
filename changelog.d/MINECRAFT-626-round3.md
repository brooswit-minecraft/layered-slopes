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

### Known gaps
- The collision shape has not been reworked to match the new eight-triangle cap fan exactly; it
  still uses the existing four-quadrant-box approximation, which was already documented as not an
  exact ramp mesh.
