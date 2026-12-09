bump: patch

### Fixed
- No behavior change; this round added diagnostics for a reported uphill movement stutter with
  `enableSlantedSlopes` on, and the results are bounded, not a confirmed root-cause finding for
  that specific real-world session. A new fast test measures the collision shape's own worst-case
  adjacent step height for SAME-LEVEL, shared-edge configurations and confirms it stays far under
  vanilla's auto-step threshold -- this bounds collision-step height for the cases it covers, but
  does not exercise a material join (e.g. sandstone meeting stone) or staggered-Y support blocks,
  so it does not rule out the specific reported crest configuration, which has untested
  characteristics. Separately, new per-tick instrumentation around `SlantedRampShapes`'s cold
  (cache-miss) shape builds measured, on a `GameTestServer` scene, a single tick spending 1088.4ms
  in cold builds -- real evidence that this cost exists and could plausibly contribute to a
  reported slowdown, not proof of what caused the specific session being investigated. Every
  nanosecond this diagnostic adds to a tick's reported total is provably real server-main-thread
  work that happened during that single tick; any cold build that cannot be cleanly attributed
  this way (its own execution spanning a tick boundary, or its time never having been read before
  the next tick's reset) is visibly counted as excluded rather than folded into the wrong tick's
  total or silently discarded, so a reported total is a real lower bound, not an exact or
  possibly-overstated one. No live capture against that real session was attempted this round.
