bump: minor

### Added
- Opt-in `enableSlantedSlopes` server config: when enabled, reshapes every
  existing registered layered block (`LayeredBlock`, `GravityLayeredBlock`,
  `LayeredGrassBlock`) in place to render and collide as a shared-corner
  slope with touching eligible neighbors, covering both floor-anchored tops
  and ceiling-anchored undersides. No new block IDs, items, or save-format
  changes; disabled by default.
