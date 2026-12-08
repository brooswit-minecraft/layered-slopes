bump: minor

### Added
- Prototype opt-in `layeredslopes:slanted_layered_dirt` companion block
  (MINECRAFT-621): floor-anchored-only, bridges to a deterministic shared
  corner height with touching eligible neighbors of the same block
  (`SharedCornerMath`, `CornerHeights`), used by a bounded (<=4-box)
  voxel-shape collision/shape approximation via vanilla's
  `getShape`/`getCollisionShape` contract. Does not affect any existing
  registered block's default state, shape, or collision -- purely
  additive new content. Top-face rendering in this slice still uses the
  stock flat per-layer-count box model (see `SlantedLayeredBlock`'s class
  doc for why true nonplanar rendering is deferred).
