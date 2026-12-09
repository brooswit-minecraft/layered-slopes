bump: patch

### Fixed
- `enableSlantedSlopes`'s shape-building (`SlantedRampShapes`) no longer rebuilds its 16x16
  box-union collision/shape approximation from scratch on every single call. Light
  occlusion/chunk smoothing during world generation queries a layered block's shape for every
  such block near spawn, well before any player joins, and that per-call rebuild (`Shapes.or`
  unions plus `VoxelShape#optimize()`) was a measurable multi-second spawn-prep stall. The build
  is now memoized by its exact `(anchor, resolved corners, own height)` inputs -- natural terrain
  generates long stretches of cells sharing the same or a small number of recurring resolved
  corner profiles, so most real calls become a cache hit instead of a fresh rebuild.
