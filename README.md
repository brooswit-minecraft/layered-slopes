# layered-slopes

Layered floor/ceiling blocks extracted from Dynamic Terrain for NeoForge 1.21.1.

NeoForge 1.21.1, Java 21. Mod ID: `layeredslopes`. MIT licensed.

Ships the layered floor/ceiling block family, extracted from
[Legacy Dynamic Terrain](https://github.com/brooswit-minecraft/legacy-dynamic-terrain)
(formerly Dynamic Terrain)
(MINECRAFT-499): `LayeredBlock`/`LayeredGrassBlock` (43 vanilla materials
plus layered grass), `LayerMath` (pure 1/16-layer arithmetic) and `Anchor`
(floor/ceiling). Covers normal block placement/stacking, block states,
shapes/collision, drops, client rendering and grass/snow/pathfinding
behavior. Grading tools, manual smoothing/terrain editing, world
generation, erosion/cave-ins and driving-surface physics are **not** part
of this mod — they stay in Dynamic Terrain, which depends on this mod's
block API instead of owning its own copy. A planned Smooth Slopes mod
(MINECRAFT-500) will extract world-generation smoothing the same way,
depending on this mod in turn.

## Install / upgrade pairing

Runs fully standalone: nothing here requires Dynamic Terrain or any
vehicle mod — it is the base layer other mods (Dynamic Terrain, the
planned Smooth Slopes) depend on, never the other way around.

**Compatibility contract — why existing worlds keep working:** every
layered block and item here is registered under the **pre-split
`dynamicterrain` registry namespace**, not `layeredslopes` (see
`LayeredSlopesMod.LEGACY_NAMESPACE`). A world that placed
`dynamicterrain:layered_dirt`, `dynamicterrain:layered_grass`, etc. before
this split keeps resolving every one of those blocks/items, with the same
`layers`/`anchor` (and `snowy` for grass) block-state properties, once
Dynamic Terrain is upgraded past this split **with Layered Slopes
installed alongside it** — this mod, not Dynamic Terrain, is now the one
that actually registers them. The same applies to data packs and tags
that reference those ids (e.g. the `minecraft:mineable/pickaxe` and
`minecraft:mineable/shovel` tag entries, and the slab<->layered recipes
under `data/dynamicterrain/recipe/`, all moved here unchanged). Upgrading
Dynamic Terrain past this split *without* installing Layered Slopes is not
a supported pairing: every `dynamicterrain:layered_*` block simply doesn't
come back, the same as removing any other mod that owns content in a
world — this mod declares no retroactive data migration because none is
needed; the registry name, property set and asset paths are byte-for-byte
unchanged from Dynamic Terrain's pre-split copy (verified against blob
`053f2699b6953378bf7e647ce424649eccf52e9c`, the pre-split
`LayeredBlock.java`).

## Test coverage — what's covered, what isn't

Headless (no game bootstrap): `LayerMathTest` covers the layer arithmetic
underlying shape/collision bounds and stacking limits. `LayeredSupportTest`
covers the shared gravity-aware support/fall decision (ordinary vs. layer-
upward vs. fall) and the merge-with-overflow arithmetic a falling stack
uses when it lands on a compatible stack. (`Anchor`/`LayeredBlock`/
`LayeredGrassBlock`/`GravityLayeredBlock`/`ClientEvents` depend on
Minecraft classes this project's plain `test` sourceSet has no classpath
access to — confirmed live, not assumed — so they aren't reachable from
there; `LayeredSupport`, like `LayerMath`, is deliberately kept
Minecraft-free so it can be.)

Every layered material -- including the new Layered End Stone -- is now
`GravityLayeredBlock` (MINECRAFT-617) and reacts to losing support
directly below/above it: re-anchoring upward, falling, merging and
landing on incompatible material. Those reactions are **not** covered by
a GameTest — only the shared decision/merge arithmetic above is, plus a
manual playtest in a disposable sandbox covering End stone, an existing
gravity-affected material (Sand) and an existing non-gravity-themed
material (Stone) as a regression check that ordinary supported placement
is unaffected; see "Still not covered" below.

Real runtime evidence: `LayeredBlockGameTests` (`ci.yml`'s "Run GameTests"
step, `./gradlew runGameTestServer` against a real NeoForge server with
only this mod installed — `scripts/check_gametest_count.py` fails closed
unless every named test below is confirmed to have actually run and
passed, so a crashed or silently-empty run cannot read as success):
- `placingAndStackingLayersUpdatesTheLayersProperty` — layers grow one at
  a time from 1 to 16 on a real registered block in a live level, a full
  block rejects further layers, and the collision shape reaches the top
  of the cell at 16 layers.
- `breakingALayeredBlockDropsOneItemPerLayer` — destroying a 5-layer
  block drops exactly 5 items.
- `legacyDynamicterrainRegistryNameStillResolves` — `dynamicterrain:layered_dirt`
  resolves, at runtime, to this mod's own registered `LayeredBlock` — the
  actual compatibility contract, not just the registration code reading
  that way.

## Slanted Layered Slopes prototype (MINECRAFT-621)

Opt-in companion block `layeredslopes:slanted_layered_dirt`
(`SlantedLayeredBlock`), floor-anchored only, for pairing with Dynamic
Immersive Vehicles and Smooth Slopes terrain. At each shared corner with
a touching eligible neighbor of this exact block, both cells agree on one
deterministic shared corner height instead of each keeping its own flat
top. Pure arithmetic (`SharedCornerMath`, headless, no Minecraft
bootstrap, see `SharedCornerMathTest`) covers: the two-height midpoint,
the four-way-junction average over whichever neighbors are actually
eligible, a mixed corner where some touching cells are ineligible, an
isolated layer with no eligible neighbor, a gap/air neighbor, and an
actual cliff/full-block-boundary height jump — none of the last four
bridge; each preserves the stock flat profile. `CornerHeights` samples
live neighbor state with plain `BlockGetter#getBlockState` calls only,
so it can never force a chunk to load; an unloaded neighbor just reads
back as ineligible.

Collision/shape (`getShape`/`getCollisionShape`, the same vanilla
contract DIV's wheel rays hit via `Level.clip` + `Block.COLLIDER`) is a
bounded voxel-shape approximation: at most 4 quadrant boxes per cell,
each topped at that quadrant's shared corner height. `SlantedLayeredBlockGameTests`
verifies: two adjacent cells at different heights agree on their shared
corner, the resulting collision shape tracks the ramp direction and
stays within the 4-box bound, an isolated layer (no eligible
same-material neighbor) keeps its exact stock flat shape, a per-state
shape cache can't short-circuit `dynamicShape()` across different live
neighbors, and render geometry and collision resolve the exact same
corner heights.

These 5 tests use the same GameTest-framework mechanism as
`LayeredBlockGameTests` (a live NeoForge server, real registered blocks,
real in-world placement/collision sampling) but are **not** part of
protected CI's gate: John's MINECRAFT-621 review (comment 57823) flagged
that an earlier version of this PR folded them into the same
`LayeredSlopesMod.MODID` namespace `ci.yml`'s `runGameTestServer` step
scans, silently widening `scripts/check_gametest_count.py`'s required
count from 5 to 10 -- exactly the "no new boot-based gate" expansion the
ticket forbids, even though no new script was added. These 5 now live
under a separate `layeredslopes_sandbox` `@GameTestHolder` namespace that
`runGameTestServer` never enables, so protected CI's gate is back to
scanning only the original 5 `LayeredBlockGameTests` and its required
count is unchanged at 5.

**Focused sandbox checklist**: run these 5 locally, before a real
DIV/Zippy playtest, with:

```sh
./gradlew runSandboxGameTestServer
```

This is a separate, opt-in Gradle run (see `build.gradle`'s `neoForge.runs.sandboxGameTestServer`)
that enables both namespaces for a human to invoke manually; nothing in
`.github/workflows/` calls it, and no script counts or gates its output --
it is evidence that still exists and still runs, just not as part of the
existing boot-based required-count gate.

**Rendering in this slice is a known, documented simplification**: it
still uses the stock flat per-layer-count box model (`SlantedLayeredBlock`'s
class doc explains why — true nonplanar top-face rendering needs
neighbor-aware model data, which in this NeoForge version requires a
`BlockEntity`-backed path, more plumbing than this first slice budgets
for). **Not covered by anything in this repo**: actual visual slope
rendering, a DIV wheel-contact/vehicle-driving comparison against stock
stepped layers, and Tayne's Zippy playtest — all need a running game and
a human, and are explicitly out of scope for this automated slice; see
the PR description for what's left for human follow-up.

The GameTest server actually booting with this mod installed is itself
standalone-load and classloading evidence. Dynamic Terrain's paired CI
build (see its `ci.yml`) compiles and runs its own tests against this
exact PR's build output — the automated evidence that the paired
adaptation compiles against this extraction's real classes, which is how
the stale `ClientEvents`/`LAYERED_GRASS` and
`LAYERED_SNOW_BLOCK` references this review flagged were actually caught.

**Still not covered, and not manually playtested in this PR:** render
(biome tint pixel output — needs a real client, not just the
`RegisterColorHandlersEvent` registration this mod wires up), mob
pathfinding over a layered slope, Dynamic Terrain *coinstalled* at
runtime (its own PR is where that's exercised, since it's the consumer),
and a representative legacy-world/save file loaded end-to-end rather than
the direct registry-resolution proof above. These remain manual/follow-up
per review guidance to keep this evidence bounded rather than building a
general test platform.

## Building

Requires a JDK 21 with `javac` on `JAVA_HOME`.

```sh
./gradlew build
```

## Releasing

Every PR that touches `src/` must add exactly one fragment under
`changelog.d/` (see `changelog.d/README.md`). Pushing to `main` with new
fragments tags a GitHub release automatically; nothing is committed back by
hand.
