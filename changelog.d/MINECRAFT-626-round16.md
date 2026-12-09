bump: patch

### Added
- `SlantedSlopesConfig#collisionGridSize` (`COLLISION_GRID_SIZE`), a SERVER-type config, default 3,
  controlling `SlantedRampShapes`'s collision-box decomposition resolution.

### Fixed
- Collision-only fix for a step-up stutter where a player climbing a layered-to-full-block crest
  (e.g. sandstone layers joining full stone) could stall for many consecutive ticks: at the
  previous fixed 16x16 grid, vanilla's own step-up logic climbed the many fine-grained risers one
  per tick instead of combining them, even though no single riser individually exceeded vanilla's
  0.6-block auto-step threshold. The default collision grid is now much coarser (3x3), which fixes
  movement on both the X and Z axes (verified with a real vanilla-size player footprint walked
  through the real production collision shapes using vanilla's own step-up algorithm, matching the
  flag-off tick count exactly).
- To keep the existing surface-fidelity guard intact at the coarser default, a cell whose own
  resolved corners risk exceeding that guard (a cheap, non-sweeping per-cell check) now escalates
  to a finer grid for that cell only, rather than paying finer-grid cost everywhere. Verified the
  escalation itself introduces no new stall where a finer cell borders an ordinary 3x3 neighbor,
  and that round 15's row-merge is no longer relied on for correctness (it can make fidelity worse
  once combined with escalation, so production no longer uses it).
