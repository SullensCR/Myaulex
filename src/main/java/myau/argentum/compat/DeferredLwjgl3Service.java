package myau.argentum.compat;

import org.taumc.celeritas.lwjgl.LWJGLService;
import org.taumc.celeritas.lwjgl.lwjgl3.LWJGL3Service;
import org.lwjgl.system.MemoryUtil;

/** Keep CPU memory operations independent of GL; select GPU capabilities on the render thread's first GL call. */
public final class DeferredLwjgl3Service implements LWJGLService {
    private volatile LWJGLService graphics;
    private volatile org.lwjgl.opengl.GLCapabilities graphicsCapabilities;

    private LWJGLService graphics() {
        var capabilities=org.lwjgl.opengl.GL.getCapabilities();
        LWJGLService service = this.graphics;
        if (service == null || graphicsCapabilities!=capabilities) {
            synchronized (this) {
                service = this.graphics;
                if (service == null || graphicsCapabilities!=capabilities) {
                    this.graphics = service = LWJGL3Service.create();
                    this.graphicsCapabilities=capabilities;
                }
            }
        }
        return service;
    }

    @Override public boolean isOpenGLVersionSupported(int a0, int a1) { return this.graphics().isOpenGLVersionSupported(a0, a1); }
    @Override public boolean isExtensionSupported(org.taumc.celeritas.lwjgl.GLExtension a0) { return this.graphics().isExtensionSupported(a0); }
    @Override public int getPointerSize() { return org.lwjgl.system.Pointer.POINTER_SIZE; }
    @Override public int glGenBuffers() { return this.graphics().glGenBuffers(); }
    @Override public void glDeleteBuffers(int a0) { this.graphics().glDeleteBuffers(a0); }
    @Override public void glBindBuffer(int a0, int a1) { this.graphics().glBindBuffer(a0, a1); }
    @Override public void glBufferData(int a0, long a1, int a2) { this.graphics().glBufferData(a0, a1, a2); }
    @Override public void glBufferData(int a0, java.nio.ByteBuffer a1, int a2) { this.graphics().glBufferData(a0, a1, a2); }
    @Override public void glBufferData(int a0, long a1, long a2, int a3) { this.graphics().glBufferData(a0, a1, a2, a3); }
    @Override public void glBufferStorage(int a0, long a1, int a2) { this.graphics().glBufferStorage(a0, a1, a2); }
    @Override public java.nio.ByteBuffer glMapBufferRange(int a0, long a1, long a2, int a3) { return this.graphics().glMapBufferRange(a0, a1, a2, a3); }
    @Override public long nglMapBuffer(int a0, int a1) { return this.graphics().nglMapBuffer(a0, a1); }
    @Override public java.nio.ByteBuffer glMapBuffer(int a0, int a1) { return this.graphics().glMapBuffer(a0, a1); }
    @Override public void glUnmapBuffer(int a0) { this.graphics().glUnmapBuffer(a0); }
    @Override public void glFlushMappedBufferRange(int a0, long a1, long a2) { this.graphics().glFlushMappedBufferRange(a0, a1, a2); }
    @Override public void glCopyBufferSubData(int a0, int a1, long a2, long a3, long a4) { this.graphics().glCopyBufferSubData(a0, a1, a2, a3, a4); }
    @Override public void glBindBufferBase(int a0, int a1, int a2) { this.graphics().glBindBufferBase(a0, a1, a2); }
    @Override public int glGenVertexArrays() { return this.graphics().glGenVertexArrays(); }
    @Override public void glDeleteVertexArrays(int a0) { this.graphics().glDeleteVertexArrays(a0); }
    @Override public void glBindVertexArray(int a0) { this.graphics().glBindVertexArray(a0); }
    @Override public void glVertexAttribPointer(int a0, int a1, int a2, boolean a3, int a4, long a5) { this.graphics().glVertexAttribPointer(a0, a1, a2, a3, a4, a5); }
    @Override public void glVertexAttribIPointer(int a0, int a1, int a2, int a3, long a4) { this.graphics().glVertexAttribIPointer(a0, a1, a2, a3, a4); }
    @Override public void glEnableVertexAttribArray(int a0) { this.graphics().glEnableVertexAttribArray(a0); }
    @Override public void glVertexAttribDivisor(int a0, int a1) { this.graphics().glVertexAttribDivisor(a0, a1); }
    @Override public int glCreateShader(int a0) { return this.graphics().glCreateShader(a0); }
    @Override public void glShaderSource(int a0, java.lang.CharSequence a1) { this.graphics().glShaderSource(a0, a1); }
    @Override public void glShaderSourceSafe(int a0, java.lang.CharSequence a1) { this.graphics().glShaderSourceSafe(a0, a1); }
    @Override public void glCompileShader(int a0) { this.graphics().glCompileShader(a0); }
    @Override public java.lang.String glGetShaderInfoLog(int a0, int a1) { return this.graphics().glGetShaderInfoLog(a0, a1); }
    @Override public int glGetShaderi(int a0, int a1) { return this.graphics().glGetShaderi(a0, a1); }
    @Override public void glDeleteShader(int a0) { this.graphics().glDeleteShader(a0); }
    @Override public int glCreateProgram() { return this.graphics().glCreateProgram(); }
    @Override public void glAttachShader(int a0, int a1) { this.graphics().glAttachShader(a0, a1); }
    @Override public void glLinkProgram(int a0) { this.graphics().glLinkProgram(a0); }
    @Override public java.lang.String glGetProgramInfoLog(int a0, int a1) { return this.graphics().glGetProgramInfoLog(a0, a1); }
    @Override public int glGetProgrami(int a0, int a1) { return this.graphics().glGetProgrami(a0, a1); }
    @Override public void glUseProgram(int a0) { this.graphics().glUseProgram(a0); }
    @Override public void glDeleteProgram(int a0) { this.graphics().glDeleteProgram(a0); }
    @Override public void glBindAttribLocation(int a0, int a1, java.lang.CharSequence a2) { this.graphics().glBindAttribLocation(a0, a1, a2); }
    @Override public void glBindFragDataLocation(int a0, int a1, java.lang.CharSequence a2) { this.graphics().glBindFragDataLocation(a0, a1, a2); }
    @Override public int glGetUniformLocation(int a0, java.lang.CharSequence a1) { return this.graphics().glGetUniformLocation(a0, a1); }
    @Override public int glGetUniformBlockIndex(int a0, java.lang.CharSequence a1) { return this.graphics().glGetUniformBlockIndex(a0, a1); }
    @Override public void glUniformBlockBinding(int a0, int a1, int a2) { this.graphics().glUniformBlockBinding(a0, a1, a2); }
    @Override public void glUniform1f(int a0, float a1) { this.graphics().glUniform1f(a0, a1); }
    @Override public void glUniform1i(int a0, int a1) { this.graphics().glUniform1i(a0, a1); }
    @Override public void glUniform1fv(int a0, java.nio.FloatBuffer a1) { this.graphics().glUniform1fv(a0, a1); }
    @Override public void glUniform2i(int a0, int a1, int a2) { this.graphics().glUniform2i(a0, a1, a2); }
    @Override public void glUniform3f(int a0, float a1, float a2, float a3) { this.graphics().glUniform3f(a0, a1, a2, a3); }
    @Override public void glUniform3fv(int a0, java.nio.FloatBuffer a1) { this.graphics().glUniform3fv(a0, a1); }
    @Override public void glUniform3fv(int a0, float[] a1) { this.graphics().glUniform3fv(a0, a1); }
    @Override public void glUniform4fv(int a0, java.nio.FloatBuffer a1) { this.graphics().glUniform4fv(a0, a1); }
    @Override public void glUniform4fv(int a0, float[] a1) { this.graphics().glUniform4fv(a0, a1); }
    @Override public void glUniformMatrix3fv(int a0, boolean a1, java.nio.FloatBuffer a2) { this.graphics().glUniformMatrix3fv(a0, a1, a2); }
    @Override public void glUniformMatrix4fv(int a0, boolean a1, java.nio.FloatBuffer a2) { this.graphics().glUniformMatrix4fv(a0, a1, a2); }
    @Override public void glDrawArrays(int a0, int a1, int a2) { this.graphics().glDrawArrays(a0, a1, a2); }
    @Override public void glDrawElementsBaseVertex(int a0, int a1, int a2, long a3, int a4) { this.graphics().glDrawElementsBaseVertex(a0, a1, a2, a3, a4); }
    @Override public void glMultiDrawElementsBaseVertex(int a0, long a1, int a2, long a3, int a4, long a5) { this.graphics().glMultiDrawElementsBaseVertex(a0, a1, a2, a3, a4, a5); }
    @Override public void glMultiDrawElementsIndirect(int a0, int a1, long a2, int a3, int a4) { this.graphics().glMultiDrawElementsIndirect(a0, a1, a2, a3, a4); }
    @Override public long glFenceSync(int a0, int a1) { return this.graphics().glFenceSync(a0, a1); }
    @Override public int glClientWaitSync(long a0, int a1, long a2) { return this.graphics().glClientWaitSync(a0, a1, a2); }
    @Override public int glGetSynci(long a0, int a1, java.nio.IntBuffer a2) { return this.graphics().glGetSynci(a0, a1, a2); }
    @Override public void glWaitSync(long a0, int a1, long a2) { this.graphics().glWaitSync(a0, a1, a2); }
    @Override public void glDeleteSync(long a0) { this.graphics().glDeleteSync(a0); }
    @Override public int glGenQueries() { return this.graphics().glGenQueries(); }
    @Override public void glDeleteQueries(int a0) { this.graphics().glDeleteQueries(a0); }
    @Override public void glBeginQuery(int a0, int a1) { this.graphics().glBeginQuery(a0, a1); }
    @Override public void glEndQuery(int a0) { this.graphics().glEndQuery(a0); }
    @Override public long glGetQueryObjectui64(int a0, int a1) { return this.graphics().glGetQueryObjectui64(a0, a1); }
    @Override public int setupDebugCallback(org.taumc.celeritas.lwjgl.DebugMessageHandler a0) { return this.graphics().setupDebugCallback(a0); }
    @Override public void disableDebugCallback() { this.graphics().disableDebugCallback(); }
    @Override public void glObjectLabel(int a0, int a1, java.lang.CharSequence a2) { this.graphics().glObjectLabel(a0, a1, a2); }
    @Override public void glPushDebugGroup(int a0, int a1, java.lang.CharSequence a2) { this.graphics().glPushDebugGroup(a0, a1, a2); }
    @Override public void glPopDebugGroup() { this.graphics().glPopDebugGroup(); }
    @Override public int glGenTextures() { return this.graphics().glGenTextures(); }
    @Override public void glGenTextures(int[] a0) { this.graphics().glGenTextures(a0); }
    @Override public void glDeleteTextures(int a0) { this.graphics().glDeleteTextures(a0); }
    @Override public void glDeleteTextures(int[] a0) { this.graphics().glDeleteTextures(a0); }
    @Override public void glBindTexture(int a0, int a1) { this.graphics().glBindTexture(a0, a1); }
    @Override public void glActiveTexture(int a0) { this.graphics().glActiveTexture(a0); }
    @Override public int glGetTexLevelParameteri(int a0, int a1, int a2) { return this.graphics().glGetTexLevelParameteri(a0, a1, a2); }
    @Override public void glCopyTexSubImage2D(int a0, int a1, int a2, int a3, int a4, int a5, int a6, int a7) { this.graphics().glCopyTexSubImage2D(a0, a1, a2, a3, a4, a5, a6, a7); }
    @Override public void glPixelStorei(int a0, int a1) { this.graphics().glPixelStorei(a0, a1); }
    @Override public void glTexImage2D(int a0, int a1, int a2, int a3, int a4, int a5, int a6, int a7, java.nio.ByteBuffer a8) { this.graphics().glTexImage2D(a0, a1, a2, a3, a4, a5, a6, a7, a8); }
    @Override public void glTexParameteri(int a0, int a1, int a2) { this.graphics().glTexParameteri(a0, a1, a2); }
    @Override public int glGenFramebuffers() { return this.graphics().glGenFramebuffers(); }
    @Override public void glDeleteFramebuffers(int a0) { this.graphics().glDeleteFramebuffers(a0); }
    @Override public void glBindFramebuffer(int a0, int a1) { this.graphics().glBindFramebuffer(a0, a1); }
    @Override public int glCheckFramebufferStatus(int a0) { return this.graphics().glCheckFramebufferStatus(a0); }
    @Override public void glFramebufferTexture2D(int a0, int a1, int a2, int a3, int a4) { this.graphics().glFramebufferTexture2D(a0, a1, a2, a3, a4); }
    @Override public void glDrawBuffers(int[] a0) { this.graphics().glDrawBuffers(a0); }
    @Override public void glBlitFramebuffer(int a0, int a1, int a2, int a3, int a4, int a5, int a6, int a7, int a8, int a9) { this.graphics().glBlitFramebuffer(a0, a1, a2, a3, a4, a5, a6, a7, a8, a9); }
    @Override public void glEnable(int a0) { this.graphics().glEnable(a0); }
    @Override public void glDisable(int a0) { this.graphics().glDisable(a0); }
    @Override public void glBlendFunc(int a0, int a1) { this.graphics().glBlendFunc(a0, a1); }
    @Override public void glBlendFuncSeparate(int a0, int a1, int a2, int a3) { this.graphics().glBlendFuncSeparate(a0, a1, a2, a3); }
    @Override public void glDepthFunc(int a0) { this.graphics().glDepthFunc(a0); }
    @Override public void glDepthMask(boolean a0) { this.graphics().glDepthMask(a0); }
    @Override public void glColorMask(boolean a0, boolean a1, boolean a2, boolean a3) { this.graphics().glColorMask(a0, a1, a2, a3); }
    @Override public void glViewport(int a0, int a1, int a2, int a3) { this.graphics().glViewport(a0, a1, a2, a3); }
    @Override public void glClear(int a0) { this.graphics().glClear(a0); }
    @Override public void glClearColor(float a0, float a1, float a2, float a3) { this.graphics().glClearColor(a0, a1, a2, a3); }
    @Override public int glGetError() { return this.graphics().glGetError(); }
    @Override public void glMatrixMode(int a0) { this.graphics().glMatrixMode(a0); }
    @Override public void glLoadMatrixf(java.nio.FloatBuffer a0) { this.graphics().glLoadMatrixf(a0); }
    @Override public int glGetInteger(int a0) { return this.graphics().glGetInteger(a0); }
    @Override public void glGetIntegerv(int a0, int[] a1) { this.graphics().glGetIntegerv(a0, a1); }
    @Override public boolean glGetBoolean(int a0) { return this.graphics().glGetBoolean(a0); }
    @Override public java.lang.String glGetString(int a0) { return this.graphics().glGetString(a0); }
    @Override public int glGetAttribLocation(int a0, java.lang.CharSequence a1) { return this.graphics().glGetAttribLocation(a0, a1); }
    @Override public org.taumc.celeritas.lwjgl.MemoryStack stackPush() { return new org.taumc.celeritas.lwjgl.lwjgl3.LWJGL3MemoryStack(org.lwjgl.system.MemoryStack.stackPush()); }
    @Override public long nmemAlloc(long a0) { return MemoryUtil.nmemAlloc(a0); }
    @Override public long nmemCalloc(long a0, long a1) { return MemoryUtil.nmemCalloc(a0, a1); }
    @Override public long nmemAlignedAlloc(long a0, long a1) { return MemoryUtil.nmemAlignedAlloc(a0, a1); }
    @Override public long nmemRealloc(long a0, long a1) { return MemoryUtil.nmemRealloc(a0, a1); }
    @Override public void nmemFree(long a0) { MemoryUtil.nmemFree(a0); }
    @Override public void nmemAlignedFree(long a0) { MemoryUtil.nmemAlignedFree(a0); }
    @Override public java.nio.ByteBuffer memAlloc(int a0) { return MemoryUtil.memAlloc(a0); }
    @Override public java.nio.ByteBuffer memCalloc(int a0) { return MemoryUtil.memCalloc(a0); }
    @Override public java.nio.ByteBuffer memRealloc(java.nio.ByteBuffer a0, int a1) { return MemoryUtil.memRealloc(a0, a1); }
    @Override public void memFree(java.nio.Buffer a0) { MemoryUtil.memFree(a0); }
    @Override public java.nio.ByteBuffer memByteBuffer(long a0, int a1) { return MemoryUtil.memByteBuffer(a0, a1); }
    @Override public long memAddress(java.nio.Buffer a0) { return MemoryUtil.memAddress(a0); }
    @Override public long memAddress(java.nio.Buffer a0, int a1) { int size;
        if (a0 instanceof java.nio.ByteBuffer) size = 1;
        else if (a0 instanceof java.nio.ShortBuffer || a0 instanceof java.nio.CharBuffer) size = 2;
        else if (a0 instanceof java.nio.IntBuffer || a0 instanceof java.nio.FloatBuffer) size = 4;
        else if (a0 instanceof java.nio.LongBuffer || a0 instanceof java.nio.DoubleBuffer) size = 8;
        else throw new IllegalArgumentException("Unsupported buffer: " + a0.getClass());
        return MemoryUtil.memAddress(a0) + (long)a1 * size; }
    @Override public void memSet(long a0, int a1, long a2) { MemoryUtil.memSet(a0, a1, a2); }
    @Override public void memCopy(long a0, long a1, long a2) { MemoryUtil.memCopy(a0, a1, a2); }
    @Override public void memPutByte(long a0, byte a1) { MemoryUtil.memPutByte(a0, a1); }
    @Override public void memPutShort(long a0, short a1) { MemoryUtil.memPutShort(a0, a1); }
    @Override public void memPutInt(long a0, int a1) { MemoryUtil.memPutInt(a0, a1); }
    @Override public void memPutFloat(long a0, float a1) { MemoryUtil.memPutFloat(a0, a1); }
    @Override public void memPutLong(long a0, long a1) { MemoryUtil.memPutLong(a0, a1); }
    @Override public void memPutAddress(long a0, long a1) { MemoryUtil.memPutAddress(a0, a1); }
    @Override public byte memGetByte(long a0) { return MemoryUtil.memGetByte(a0); }
    @Override public short memGetShort(long a0) { return MemoryUtil.memGetShort(a0); }
    @Override public int memGetInt(long a0) { return MemoryUtil.memGetInt(a0); }
    @Override public float memGetFloat(long a0) { return MemoryUtil.memGetFloat(a0); }
    @Override public long memGetLong(long a0) { return MemoryUtil.memGetLong(a0); }
    @Override public long memGetAddress(long a0) { return MemoryUtil.memGetAddress(a0); }
    @Override public java.nio.ByteBuffer memSlice(java.nio.ByteBuffer a0, int a1, int a2) { return MemoryUtil.memSlice(a0, a1, a2); }
}
