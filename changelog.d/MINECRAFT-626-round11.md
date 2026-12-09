bump: patch

### Fixed
- No behavior change; this round investigated a reported uphill movement stutter with
  `enableSlantedSlopes` on. The collision shape's own worst-case adjacent step height was measured
  and confirmed far under vanilla's auto-step threshold, ruling out a collision/clipping cause.
  Added lightweight per-tick instrumentation around `SlantedRampShapes`'s cold (cache-miss) shape
  builds, which directly caught a single server tick spending 864.8ms in cold builds -- evidence
  that still-expensive cold builds (not movement clipping) are the live suspect for the reported
  slowdown.
