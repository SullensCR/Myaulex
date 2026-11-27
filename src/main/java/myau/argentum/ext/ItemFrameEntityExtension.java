package myau.argentum.ext;

/** Frame state owned by the terrain block-entity baker; the native renderer consumes it for suppression. */
public interface ItemFrameEntityExtension {
    default long argentum$getBakedFrame() { return 0L; }
    default void argentum$setBakedFrame(long state) { }

    /** Unique installed-section token; prevents a stale section close from clearing a newer owner's state. */
    default long argentum$getBakedFrameOwner() { return 0L; }
    default void argentum$setBakedFrameOwner(long owner) { }
}
