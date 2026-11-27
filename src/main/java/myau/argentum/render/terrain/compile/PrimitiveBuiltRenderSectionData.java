package myau.argentum.render.terrain.compile;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.tileentity.TileEntity;
import org.embeddedt.embeddium.impl.render.chunk.data.MinecraftBuiltRenderSectionData;
import myau.argentum.render.blockentity.BakedBlockEntitySnapshot;
import myau.argentum.render.blockentity.BakedItemFrames;
import myau.argentum.render.blockentity.BannerBaking;

import java.util.ArrayList;
import java.util.List;

/** CPU terrain data and the snapshot pins required by its installed mesh. */
public final class PrimitiveBuiltRenderSectionData extends MinecraftBuiltRenderSectionData<TextureAtlasSprite, TileEntity> implements AutoCloseable {
    private final List<BakedBlockEntitySnapshot> snapshots = new ArrayList<>();
    private final List<TileEntity> staticBanners = new ArrayList<>();
    private final List<BakedItemFrames.Baked> frames = new ArrayList<>();
    private List<BakedBlockEntitySnapshot.OwnershipKey> snapshotKeys = List.of();
    private List<TileEntity> staticBannerKeys = List.of();
    private List<BakedItemFrames.Baked> frameKeys = List.of();
    private long frameOwner;
    private boolean adopted;
    private boolean closed;
    private boolean retryBlockEntities;

    public void retain(BakedBlockEntitySnapshot snapshot) {
        this.snapshots.add(snapshot);
    }

    /** Records a banner whose static parts were baked but whose native cloth stays dynamic. */
    public void retainStaticBanner(TileEntity tile) {
        this.staticBanners.add(tile);
    }

    /** Installs native suppression only after this data is the section's installed mesh. */
    public void retainFrame(net.minecraft.entity.item.EntityItemFrame entity, long state) {
        if (entity != null) this.frames.add(new BakedItemFrames.Baked(entity, state));
    }

    public boolean hasStaticBanner(TileEntity tile) {
        return this.staticBannerKeys.stream().anyMatch(candidate -> candidate == tile);
    }

    public void requestBlockEntityRetry() { this.retryBlockEntities = true; }
    public boolean needsBlockEntityRetry() { return this.retryBlockEntities; }
    public boolean consumeBlockEntityRetry() {
        boolean retry = this.retryBlockEntities;
        this.retryBlockEntities = false;
        return retry;
    }

    /** Suppression becomes visible only for data installed by the section manager. */
    public void adopt() {
        if (this.adopted) return;
        if (this.closed) throw new IllegalStateException("retired section data cannot be adopted");
        this.adopted = true;
        for (TileEntity tile : this.staticBannerKeys) BannerBaking.install(tile);
        if (!this.frameKeys.isEmpty()) {
            this.frameOwner = BakedItemFrames.nextOwner();
            for (BakedItemFrames.Baked frame : this.frameKeys)
                BakedItemFrames.install(frame.entity(), frame.state(), this.frameOwner);
        }
    }

    public void releaseUnlessAdopted() {
        if (!this.adopted) this.close();
    }

    @Override public void bake() {
        super.bake();
        this.snapshotKeys = this.snapshots.stream().map(BakedBlockEntitySnapshot::ownershipKey).toList();
        this.staticBannerKeys = List.copyOf(this.staticBanners);
        this.frameKeys = List.copyOf(this.frames);
    }

    @Override public synchronized void close() {
        if (this.closed) return;
        this.closed = true;
        if (this.adopted) {
            for (TileEntity tile : this.staticBannerKeys) BannerBaking.retire(tile);
            for (BakedItemFrames.Baked frame : this.frameKeys)
                BakedItemFrames.retire(frame.entity(), frame.state(), this.frameOwner);
        }
        for (var snapshot : this.snapshots) snapshot.close();
    }

    @Override public boolean equals(Object other) {
        return other instanceof PrimitiveBuiltRenderSectionData data && super.equals(other)
                && this.snapshotKeys.equals(data.snapshotKeys)
                && this.staticBannerKeys.equals(data.staticBannerKeys)
                && this.frameKeys.equals(data.frameKeys);
    }

    @Override public int hashCode() {
        return 31 * (31 * super.hashCode() + this.snapshotKeys.hashCode()) + this.frameKeys.hashCode();
    }
}
