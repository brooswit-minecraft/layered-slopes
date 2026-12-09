bump: patch

### Fixed
- `LayeredBlock#getShape` (used for light occlusion/chunk smoothing during world generation, not
  entity collision) no longer goes through the expensive 16x16 box-union fan-matching shape build.
  It now returns a cheap O(1) bounding-box approximation instead, since real terrain generates
  mostly-unique resolved corner profiles that defeated round 4's memoization on this path and
  stalled a fresh world join for minutes. `getCollisionShape` is unaffected and still builds the
  full fan-matching shape.
- `SlantedRampShapes`'s cold shape build (`buildUncached`) now unions its boxes via a balanced
  binary tree instead of a left-to-right sequential fold, roughly halving its own cost
  independently of the above.
