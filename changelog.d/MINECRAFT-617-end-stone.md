bump: minor

### Added
- Layered End Stone under the additive `dynamicterrain:layered_end_stone` ID.
- Shared `GravityLayeredBlock`: losing support below an unsupported
  floor-anchored stack now re-anchors it as a ceiling layer when the cell
  above is still supported, or drops it straight down when neither side
  is, merging into a compatible floor stack it lands on (capacity-capped,
  overflow spilling into the cell above) or resting as a new stack on
  anything else. Applied to Layered End Stone, Layered Sand and Layered
  Gravel; every other material's ordinary supported behavior is unchanged.
