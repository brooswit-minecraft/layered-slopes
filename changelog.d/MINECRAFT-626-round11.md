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
  (cache-miss) shape builds measured, on a `GameTestServer` scene (attributed to the real server
  main thread, within one real tick's boundary), a single tick spending 1088.4ms in cold builds --
  real evidence that this cost exists and could plausibly contribute to a reported slowdown, not
  proof of what caused the specific session being investigated. No live capture against that real
  session was attempted this round.
