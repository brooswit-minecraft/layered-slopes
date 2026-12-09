bump: patch

### Fixed
- Layered grass's solid black side bands (both `enableSlantedSlopes` off and
  on) were a render-type regression, not a lighting/ambient-occlusion issue:
  the per-state baked-model wrapper MINECRAFT-625 introduced (applied
  unconditionally, regardless of the flag) never delegated
  `BakedModel#getRenderTypes`, so every layered block silently rendered via
  the solid chunk layer instead of the model's own declared `cutout_mipped`
  layer -- harmless for opaque materials, but it let the grass overlay
  texture's transparent pixels paint through as literal black instead of
  being discarded. The wrapper now extends NeoForge's `BakedModelWrapper`
  instead of reimplementing `BakedModel` by hand, so this (and any other
  method) can never again be silently left undelegated. The prior,
  ineffective `"ambientocclusion": false` added to the grass models for this
  symptom is reverted.
- A natural terrain step where two eligible layered columns meet only
  because one sits a block higher/lower than the other now bridges to one
  exact shared world-space corner height when both columns' own geometry can
  represent it, and otherwise stays unbridged (never a mismatched
  approximation on one side), instead of staying unbridged just because the
  neighbor wasn't at the exact same world Y.
- A ceiling-anchored layered block's side walls now wind correctly; they
  no longer render back-face-culled/see-through from the expected viewing
  angle.
