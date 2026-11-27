package myau.argentum.render.blockentity;

import myau.argentum.ext.SignBlockEntityExtension;
import myau.argentum.ext.SkullBlockEntityExtension;
import net.minecraft.block.BlockChest;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.renderer.tileentity.TileEntityBannerRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityEnderChestRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.client.renderer.tileentity.TileEntitySkullRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityBanner;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.tileentity.TileEntityEnderChest;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.entity.item.EntityItemFrame;
import net.minecraft.util.BlockPos;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/** Client-thread input snapshot for the later worker-side block-entity baker.
 * Slot pins retain prepared entries only; each region already borrows its initial texel array by reference.
 */
public final class BakedBlockEntitySnapshot implements AutoCloseable {
    public enum ChestType { NORMAL, TRAPPED, ENDER, UNKNOWN }

    public sealed interface Data permits Chest, EnderChest, Skull, Sign, Banner, Frame { }
    public record Position(int x, int y, int z) { }
    public record Chest(float lid, float previousLid, int viewers, ChestType type) implements Data {
        public boolean open() { return BakedBlockEntities.isOpen(lid, previousLid, viewers); }
    }
    public record EnderChest(float lid, float previousLid, int viewers, ChestType type) implements Data {
        public boolean open() { return BakedBlockEntities.isOpen(lid, previousLid, viewers); }
    }
    public record Skull(int type, int rotation, SlotSheet.Entry playerHead) implements Data {
        public boolean bakeable() { return type != 3 || playerHead != null; }
    }
    public record Sign(boolean hasText, int editingLine, boolean bakeable, SignText layout) implements Data { }
    /** The Core banner model reads only the supplied block state; this marker preserves supported-kind dispatch. */
    public record Banner() implements Data { }
    /** Item-frame models, map entry and item tints are resolved on the client thread; the worker only emits geometry. */
    public record Frame(EntityItemFrame entity, long state, float yaw, int rotation, IBakedModel model,
                        IBakedModel item, int[] tints, SlotSheet.Entry map, boolean reverse) implements Data {
        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Frame frame)) return false;
            return this.state == frame.state && Float.compare(this.yaw, frame.yaw) == 0
                    && this.rotation == frame.rotation && this.entity == frame.entity
                    && this.model == frame.model && this.item == frame.item && this.map == frame.map
                    && this.reverse == frame.reverse && Arrays.equals(this.tints, frame.tints);
        }
        @Override public int hashCode() {
            int result = Long.hashCode(this.state);
            result = 31 * result + Float.floatToIntBits(this.yaw);
            result = 31 * result + this.rotation;
            result = 31 * result + System.identityHashCode(this.entity);
            result = 31 * result + System.identityHashCode(this.model);
            result = 31 * result + System.identityHashCode(this.item);
            result = 31 * result + System.identityHashCode(this.map);
            result = 31 * result + Boolean.hashCode(this.reverse);
            return 31 * result + Arrays.hashCode(this.tints);
        }
    }
    public record Value(Position position, IBlockState blockState, Class<?> rendererClass, Data data) { }

    private final Value value;
    private final List<SlotSheet.Entry> pins;
    private final OwnershipKey ownershipKey;
    private boolean closed;

    static BakedBlockEntitySnapshot create(Value value, Collection<SlotSheet.Entry> pins) {
        return new BakedBlockEntitySnapshot(value, pins);
    }

    private BakedBlockEntitySnapshot(Value value, Collection<SlotSheet.Entry> pins) {
        this.value = value;
        this.pins = List.copyOf(pins);
        this.ownershipKey = new OwnershipKey(value);
    }

    /** Unsupported classes/failed page pins return null; missing assets stay in fallback data. No uploads or GL work. */
    public static BakedBlockEntitySnapshot capture(Minecraft minecraft, TileEntity tile, Class<?> rendererClass,
                                                    IBlockState state, BlockPos position) {
        if (minecraft == null || !minecraft.isCallingFromMinecraftThread())
            throw new IllegalStateException("Block-entity snapshots must be captured on the Minecraft client thread");
        if (tile == null || rendererClass == null || state == null || position == null) return null;

        Data data;
        LinkedHashSet<SlotSheet.Entry> neededPins = new LinkedHashSet<>();
        boolean published = false;
        try {
            if (tile.getClass() == TileEntityChest.class && rendererClass == TileEntityChestRenderer.class) {
                TileEntityChest chest = (TileEntityChest) tile;
                int type = chest.getChestType();
                data = new Chest(chest.lidAngle, chest.prevLidAngle, chest.numPlayersUsing,
                        type == 1 ? ChestType.TRAPPED : type == 0 ? ChestType.NORMAL : ChestType.UNKNOWN);
            } else if (tile.getClass() == TileEntityEnderChest.class && rendererClass == TileEntityEnderChestRenderer.class) {
                TileEntityEnderChest chest = (TileEntityEnderChest) tile;
                data = new EnderChest(chest.lidAngle, chest.prevLidAngle, chest.numPlayersUsing, ChestType.ENDER);
            } else if (tile.getClass() == TileEntitySkull.class && rendererClass == TileEntitySkullRenderer.class) {
                TileEntitySkull skull = (TileEntitySkull) tile;
                SlotSheet.Entry head = skull.getSkullType() == 3
                        ? ((SkullBlockEntityExtension) skull).argentum$getBakedHead() : null;
                if (head != null && !head.acquire()) head = null;
                else if (head != null) neededPins.add(head);
                data = new Skull(skull.getSkullType(), skull.getSkullRotation(), head);
            } else if (tile.getClass() == TileEntitySign.class && rendererClass == TileEntitySignRenderer.class) {
                TileEntitySign sign = (TileEntitySign) tile;
                boolean hasText = BakedBlockEntities.hasText(sign);
                SignText layout = ((SignBlockEntityExtension) sign).argentum$getBakedText();
                boolean bakeable = hasText && sign.lineBeingEdited < 0 && layout != null && layout.bakeable();
                if (bakeable) {
                    var font = minecraft.fontRendererObj;
                    var atlas = minecraft.getTextureMapBlocks();
                    String name = font == null ? null : BakedBlockEntities.fontSprite(font.argentum$getFontLocation());
                    bakeable = atlas != null && name != null
                            && layout.current(sign.signText, font, atlas.argentum$getEntityTextureRegions().get(name));
                }
                if (bakeable) {
                    for (SlotSheet.Entry page : layout.pages()) {
                        if (!neededPins.contains(page)) {
                            if (!page.acquire()) {
                                return null;
                            }
                            neededPins.add(page);
                        }
                    }
                }
                data = new Sign(hasText, sign.lineBeingEdited, bakeable, bakeable ? layout : null);
            } else if (tile.getClass() == TileEntityBanner.class && rendererClass == TileEntityBannerRenderer.class) {
                data = new Banner();
            } else {
                return null;
            }
            Value value = new Value(new Position(position.getX(), position.getY(), position.getZ()), state,
                    rendererClass, data);
            var snapshot = new BakedBlockEntitySnapshot(value, neededPins);
            published = true;
            return snapshot;
        } finally {
            if (!published) release(neededPins);
        }
    }

    private static void release(Iterable<SlotSheet.Entry> entries) {
        for (SlotSheet.Entry entry : entries) entry.release();
    }

    /** Drops client-captured pins before queueing; the worker must reacquire before it can see a Value. */
    public synchronized Handoff handoff() {
        if (this.closed) throw new IllegalStateException("Block-entity snapshot is closed");
        this.closed = true;
        List<SlotSheet.Entry> queuedPins = this.pins;
        release(this.pins);
        return new Handoff(this.value, queuedPins);
    }

    public static final class OwnershipKey {
        private final Position position;
        private final IBlockState blockState;
        private final Class<?> rendererClass;
        private final Data data;
        private OwnershipKey(Value value) {
            this.position = value.position();
            this.blockState = value.blockState();
            this.rendererClass = value.rendererClass();
            this.data = value.data();
        }
        @Override public boolean equals(Object other) {
            return other instanceof OwnershipKey key && this.position.equals(key.position)
                    && this.blockState.equals(key.blockState) && this.rendererClass == key.rendererClass
                    && this.data.equals(key.data);
        }
        @Override public int hashCode() {
            return java.util.Objects.hash(this.position, this.blockState, System.identityHashCode(this.rendererClass), this.data);
        }
    }

    public static final class Handoff {
        private final Value value;
        private final List<SlotSheet.Entry> pins;

        private Handoff(Value value, List<SlotSheet.Entry> pins) {
            this.value = value;
            this.pins = List.copyOf(pins);
        }

        /** Uses only frozen values and Entry.acquire(); no client or live tile state is consulted. */
        public BakedBlockEntitySnapshot tryAcquire() {
            var acquired = new java.util.ArrayList<SlotSheet.Entry>(this.pins.size());
            try {
                for (SlotSheet.Entry entry : this.pins) {
                    if (!entry.acquire()) {
                        release(acquired);
                        return null;
                    }
                    acquired.add(entry);
                }
                return new BakedBlockEntitySnapshot(this.value, acquired);
            } catch (RuntimeException | Error failure) {
                try { release(acquired); }
                catch (RuntimeException | Error cleanup) { if (failure != cleanup) failure.addSuppressed(cleanup); }
                throw failure;
            }
        }
    }

    public OwnershipKey ownershipKey() { return this.ownershipKey; }

    public boolean hasUnavailablePlayerHead() {
        return this.value().data() instanceof Skull skull && skull.playerHead() != null && !skull.playerHead().use();
    }

    public synchronized Value value() {
        if (this.closed) throw new IllegalStateException("Block-entity snapshot is closed");
        return this.value;
    }

    @Override public synchronized void close() {
        if (this.closed) return;
        this.closed = true;
        release(this.pins);
    }
}
