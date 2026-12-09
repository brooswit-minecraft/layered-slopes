bump: patch

### Fixed
- Slanted ramps (`enableSlantedSlopes`) no longer leave stale flat grass
  faces, wrong dirt-sprite fallbacks, or z-fighting seams on generated cap
  and side geometry; both the base and tinted overlay render passes grass
  needs are now preserved on the ramp.
- Layered grass's flat (non-slanted) side faces no longer render as dark
  bands.
- A lighting-engine shape query can no longer force a synchronous
  cross-thread chunk load, which could deadlock Save and Quit.
- A grid vertex where eligible layered blocks touch only diagonally now
  resolves one shared corner height instead of staying unbridged.
