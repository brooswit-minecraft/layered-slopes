bump: patch

### Fixed
- The three-tier corner-height rule's "full height" override no longer fires for any non-layered,
  non-air neighbor. It now checks whether that neighbor is an actual solid full cube
  (`BlockState#isCollisionShapeFullBlock`); a non-solid block such as bamboo or a flower is
  treated as empty (zero height), the same tier as air, instead of incorrectly forcing the
  corner to full height.
- `SlantedSlopesConfig#isEnabled` no longer throws when the common config isn't in a readable
  state. This previously crashed a chunk-render worker still tessellating a layered block during
  client config teardown ("Cannot get config value before config is loaded"), on top of the
  already-known pre-load edge at block registration time; both edges now safely read as disabled.
