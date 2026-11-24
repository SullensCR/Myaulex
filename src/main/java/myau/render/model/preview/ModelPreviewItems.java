package myau.render.model.preview;

import java.util.List;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Held-item choices for the hidden preview: explicit stacks, no player or world. */
public final class ModelPreviewItems {
    private record Entry(String id, String displayName) { }

    private static final List<Entry> ENTRIES = List.of(
            new Entry("empty", "Empty"),
            new Entry("diamond_sword", "Diamond Sword"),
            new Entry("stone", "Stone"),
            new Entry("apple", "Apple"),
            new Entry("bow", "Bow"),
            new Entry("stick", "Stick"),
            new Entry("torch", "Torch"),
            new Entry("arrow", "Arrow"),
            new Entry("diamond_pickaxe", "Diamond Pickaxe"),
            new Entry("snowball", "Snowball"),
            new Entry("egg", "Egg"),
            new Entry("ender_pearl", "Ender Pearl"),
            new Entry("potion", "Potion"));

    private ModelPreviewItems() { }

    public static List<String> ids() {
        return ENTRIES.stream().map(Entry::id).toList();
    }

    public static int size() {
        return ENTRIES.size();
    }

    public static boolean contains(String id) {
        return indexOf(id) >= 0;
    }

    public static int indexOf(String id) {
        for (int i = 0; i < ENTRIES.size(); i++) if (ENTRIES.get(i).id().equals(id)) return i;
        return -1;
    }

    public static String idAt(int index) {
        return ENTRIES.get(Math.floorMod(index, ENTRIES.size())).id();
    }

    public static String displayName(String id) {
        int index = indexOf(id);
        return index < 0 ? id : ENTRIES.get(index).displayName();
    }

    public static ItemStack create(String id) {
        if (!contains(id)) throw new IllegalArgumentException("Unknown preview item: " + id);
        if ("empty".equals(id)) return null;
        if (!Bootstrap.isRegistered()) Bootstrap.register();
        Item item = switch (id) {
            case "diamond_sword" -> Items.diamond_sword;
            case "stone" -> Item.getItemFromBlock(Blocks.stone);
            case "apple" -> Items.apple;
            case "bow" -> Items.bow;
            case "stick" -> Items.stick;
            case "torch" -> Item.getItemFromBlock(Blocks.torch);
            case "arrow" -> Items.arrow;
            case "diamond_pickaxe" -> Items.diamond_pickaxe;
            case "snowball" -> Items.snowball;
            case "egg" -> Items.egg;
            case "ender_pearl" -> Items.ender_pearl;
            case "potion" -> Items.potionitem;
            default -> throw new IllegalArgumentException("Unknown preview item: " + id);
        };
        if (item == null) throw new IllegalStateException("Preview item is not registered: " + id);
        return new ItemStack(item);
    }
}
