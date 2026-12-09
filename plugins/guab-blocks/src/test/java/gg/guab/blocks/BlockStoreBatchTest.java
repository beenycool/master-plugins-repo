package gg.guab.blocks;

import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Batch tagging is exercised with jinx blocks: unlike fake blocks they do not
 * need {@code BlockStore.isSimpleSolid}, which touches Paper's Material registry
 * and therefore needs a live server.
 */
class BlockStoreBatchTest {

    @Test
    void oneCommandBatchWritesBlocksYmlOnce(@TempDir Path temp) {
        AtomicInteger saves = new AtomicInteger();
        BlockStore store = store(temp, saves);
        World world = world("world");
        List<Block> candidates = new ArrayList<>();
        // /guabblocks add fake 8 expands to 17x17 = 289 positions.
        for (int x = 0; x < 17; x++) {
            for (int z = 0; z < 17; z++) {
                candidates.add(block(world, x, 64, z));
            }
        }

        assertEquals(289, store.addAll(candidates, PrankType.JINX));
        assertEquals(289, store.size());
        assertEquals(1, saves.get(), "one command batch must write blocks.yml once");
    }

    @Test
    void repeatedBatchAddsWriteOncePerBatch(@TempDir Path temp) {
        AtomicInteger saves = new AtomicInteger();
        BlockStore store = store(temp, saves);
        World world = world("world");

        store.addAll(List.of(block(world, 1, 64, 0), block(world, 2, 64, 0)), PrankType.JINX);
        store.addAll(List.of(block(world, 3, 64, 0)), PrankType.JINX);

        assertEquals(3, store.size());
        assertEquals(2, saves.get(), "each batch gets exactly one write");
    }

    @Test
    void emptyBatchDoesNotTouchTheDisk(@TempDir Path temp) {
        AtomicInteger saves = new AtomicInteger();
        BlockStore store = store(temp, saves);

        assertEquals(0, store.addAll(List.of(), PrankType.JINX));
        assertEquals(0, store.addAll(null, PrankType.JINX));
        assertEquals(0, store.size());
        assertEquals(0, saves.get());
    }

    @Test
    void singleAddStillWritesImmediately(@TempDir Path temp) {
        AtomicInteger saves = new AtomicInteger();
        BlockStore store = store(temp, saves);
        World world = world("world");

        assertTrue(store.add(block(world, 1, 64, 0), PrankType.JINX));
        assertTrue(store.add(block(world, 2, 64, 0), PrankType.JINX));

        assertEquals(2, saves.get(), "single adds keep their write-through behaviour");
    }

    private static BlockStore store(Path temp, AtomicInteger saves) {
        return new BlockStore(temp.resolve("blocks.yml").toFile(), null,
                yaml -> saves.incrementAndGet());
    }

    private static World world(String name) {
        return (World) Proxy.newProxyInstance(World.class.getClassLoader(),
                new Class<?>[] { World.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "toString" -> "World[" + name + "]";
                    case "hashCode" -> name.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Block block(World world, int x, int y, int z) {
        return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(),
                new Class<?>[] { Block.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getWorld" -> world;
                    case "getX" -> x;
                    case "getY" -> y;
                    case "getZ" -> z;
                    case "toString" -> "Block[" + x + "," + y + "," + z + "]";
                    case "hashCode" -> Objects.hash(x, y, z);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
