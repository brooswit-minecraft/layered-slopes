import unittest

from check_layered_resources import registered_material_names

SAMPLE_JAVA = """
public static final DeferredBlock<LayeredBlock> LAYERED_STONE = registerLayered("layered_stone", Blocks.STONE);
public static final DeferredBlock<LayeredBlock> LAYERED_OBSIDIAN = registerLayered("layered_obsidian", Blocks.OBSIDIAN);
public static final DeferredBlock<LayeredBlock> LAYERED_GRASS = BLOCKS.registerBlock("layered_grass",
        LayeredGrassBlock::new, BlockBehaviour.Properties.ofFullCopy(Blocks.GRASS_BLOCK).noOcclusion());
"""


class RegisteredMaterialNamesTest(unittest.TestCase):
    def test_finds_every_registerLayered_call(self):
        self.assertEqual(registered_material_names(SAMPLE_JAVA),
                          {"layered_stone", "layered_obsidian", "layered_grass"})

    def test_empty_source_fails_closed_instead_of_silently_passing(self):
        with self.assertRaises(SystemExit):
            registered_material_names("no registry calls in here")


if __name__ == "__main__":
    unittest.main()
