package org.taumc.celeritas.lwjgl;

/** V2 LWJGL 3 only: upstream eager capability discovery prevents CPU workers and headless meshing. */
public final class LWJGLServiceProvider {
    public static final LWJGLService LWJGL = new myau.argentum.compat.DeferredLwjgl3Service();
    public static final int POINTER_SIZE = org.lwjgl.system.Pointer.POINTER_SIZE;
    public static final long NULL = 0L;
    private LWJGLServiceProvider() { }
}
