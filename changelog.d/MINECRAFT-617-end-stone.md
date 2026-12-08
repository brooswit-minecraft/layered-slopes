bump: minor

### Added
- Layered End Stone under the additive `dynamicterrain:layered_end_stone` ID.

### Changed
- Every layered material (`GravityLayeredBlock`, including Layered Grass)
  now reacts to losing support directly below or above it: an unsupported
  floor-anchored stack re-anchors as a ceiling layer when the cell above is
  still supported, or drops straight down when neither side is, merging
  into a compatible floor stack it lands on (capacity-capped, overflow
  spilling into the cell above) or resting as a new stack on anything
  else. Ordinary supported placement/stacking is unchanged for every
  material -- this only changes what happens when support is removed.
