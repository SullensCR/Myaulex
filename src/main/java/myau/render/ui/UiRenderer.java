package myau.render.ui;

import java.awt.image.BufferedImage;
import java.nio.FloatBuffer;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;
import org.lwjgl.opengl.GL12;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import myau.render.font.TextEngine;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL;

/** Client-owned renderer. Native text and graphics are initialized only on demand. */
public final class UiRenderer implements AutoCloseable {
    public enum Surface { BOOT, LOADING, HUD, SCREEN }
    private record TextKey(String text, TextEngine.Style style, float scale, long generation) {}
    private record TileKey(TextKey text, int x, int y) {}
    private record TextShadowKey(TextKey text, float sigma) {}
    private record IconKey(int size, boolean shadow) {}
    private record ImageShadowKey(BufferedImage image, float sigma) {}
    private record ImageTexture(int texture, int bytes) {}
    private record Clip(UiRect bounds, UiRect rounded, float radius) {}
    private static final int IMAGE_CACHE_ENTRIES = 256, IMAGE_CACHE_BYTES = 32 * 1024 * 1024;
    private final LinkedHashMap<BufferedImage, ImageTexture> images = new LinkedHashMap<>(16, .75f, true);
    /** Textures drawn this frame stay resident; a crowded frame must not re-upload itself every frame. */
    private final Set<BufferedImage> frameImages = Collections.newSetFromMap(new IdentityHashMap<>());
    private int[] imagePixels = new int[0];
    private ByteBuffer imageUpload;
    private int imageBytes, imageUploads;
    private static final int STRIDE = 16;
    private static final int VERTEX_CAPACITY = 4096;
    private final FloatBuffer vertices = BufferUtils.createFloatBuffer(STRIDE * VERTEX_CAPACITY);
    /** CPU staging: one array write per float beats a direct-buffer put per component. */
    private final float[] staged = new float[STRIDE * VERTEX_CAPACITY];
    private int stagedFloats;
    private final ArrayDeque<Clip> clips = new ArrayDeque<>();
    private final FloatBuffer clipBoxes = BufferUtils.createFloatBuffer((UiShader.MAX_ROUND_CLIPS + 1) * 4);
    private final FloatBuffer clipRadii = BufferUtils.createFloatBuffer(UiShader.MAX_ROUND_CLIPS + 1);
    private long clipRevision;
    private final Surface[] surfaceStack = new Surface[16];
    private final String[] surfaceNames = new String[16];
    private int surfaceDepth;
    private final UiMaskAtlas atlas = new UiMaskAtlas();
    private final UiBackdrop backdrop = new UiBackdrop();
    private final UiComposite[] composites = {new UiComposite(), new UiComposite(), new UiComposite(), new UiComposite()};
    private record CompositeFrame(int parent, int clipDepth, float opacity, float zoom, UiComposite target) {}
    private final ArrayDeque<CompositeFrame> compositeStack = new ArrayDeque<>();
    private UiShader compositeShader;
    private UiShader highlightBorder;
    private boolean compositionUnavailable;
    private final LinkedHashSet<Integer> missingGlyphs = new LinkedHashSet<>();
    private TextEngine text;
    private UiShader shapes, masks, imageShader, down, up, blurred;
    private UiShader maskedBackdrop;
    private UiShader batchShader;
    private int batchTexture, vertexCount, physicalWidth, physicalHeight, savedProgram,
            savedBuffer, savedActiveTexture, savedClientTexture, savedMatrixMode, savedFramebuffer;
    private float width, height, scale;
    private int layer, submissions, blurPasses;
    private boolean active;
    private Thread owner;
    private long revision;
    private String failure;

    public void enterSurface(Surface surface, Object owner) {
        if (surface == null) throw new IllegalArgumentException("Missing UI surface");
        if(surfaceDepth==surfaceStack.length) throw new IllegalStateException("UI surface nesting limit");
        surfaceStack[surfaceDepth]=surface;
        surfaceNames[surfaceDepth]=owner==null?surface.name():owner.getClass().getName();
        surfaceDepth++;
    }
    public void leaveSurface() {
        if (surfaceDepth==0) throw new IllegalStateException("No active UI surface");
        surfaceStack[--surfaceDepth]=null; surfaceNames[surfaceDepth]=null;
    }
    public Surface surface() { return surfaceDepth==0?null:surfaceStack[surfaceDepth-1]; }
    /** Physical pixels per logical UI unit for the active frame. */
    public float pixelScale() { return active ? scale : 1; }
    public String surfaceIdentity() { return surfaceDepth==0?"none":surfaceNames[surfaceDepth-1]; }

    public void beginFrame(int physicalWidth, int physicalHeight, float width, float height) {
        if (active) throw new IllegalStateException("Nested UI frames");
        if (physicalWidth < 1 || physicalHeight < 1 || !Float.isFinite(width) || !Float.isFinite(height) || width <= 0 || height <= 0)
            throw new IllegalArgumentException("Invalid UI viewport");
        if (owner != null && owner != Thread.currentThread()) throw new IllegalStateException("UI graphics require the render thread");
        if (!GL.getCapabilities().OpenGL20) throw new IllegalStateException("Renderer Lab requires OpenGL 2.0 shaders");
        owner = Thread.currentThread();
        this.physicalWidth=physicalWidth; this.physicalHeight=physicalHeight; this.width=width; this.height=height;
        scale=physicalHeight/height;
        savedProgram=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        savedBuffer=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        savedActiveTexture=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        savedClientTexture=GL11.glGetInteger(GL13.GL_CLIENT_ACTIVE_TEXTURE);
        savedMatrixMode=GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        savedFramebuffer=OpenGlHelper.framebufferSupported ? GL11.glGetInteger(0x8CA6) : 0;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS); GL11.glPushClientAttrib(GL11.GL_CLIENT_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity(); GL11.glOrtho(0,width,height,0,-1,1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); GL11.glLoadIdentity();
        active=true;
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDepthMask(false); GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_LIGHTING); GL11.glDisable(GL11.GL_FOG); GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND); GL14.glBlendFuncSeparate(GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_TEXTURE_2D); GL11.glViewport(0,0,physicalWidth,physicalHeight);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,0);
            GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
            GL11.glDisableClientState(GL11.GL_INDEX_ARRAY);
            GL11.glDisableClientState(GL11.GL_EDGE_FLAG_ARRAY);
            initializeShaders();
            vertices.clear(); vertexCount=0; stagedFloats=0; frameImages.clear(); batchShader=null; layer=0; submissions=blurPasses=0; revision++;
            missingGlyphs.clear(); clips.clear(); clips.push(new Clip(new UiRect(0,0,width,height),null,0)); applyClip();
        } catch (RuntimeException failure) {
            this.failure=failure.getMessage(); restore(); throw failure;
        }
    }
    private void initializeShaders() {
        if (shapes != null) return;
        if (GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE) < UiMaskAtlas.SIZE)
            throw new IllegalStateException("Renderer Lab needs 2048-pixel texture support");
        try {
            shapes=new UiShader(UiShader.SHAPE); masks=new UiShader(UiShader.MASK); imageShader=new UiShader(UiShader.IMAGE);
            if(OpenGlHelper.framebufferSupported) {
                down=new UiShader(UiShader.DOWN); up=new UiShader(UiShader.UP); blurred=new UiShader(UiShader.BACKDROP);
            }
        } catch (RuntimeException failure) { disposeGraphics(); throw failure; }
    }
    public void endFrame() {
        requireFrame();
        try {
            flush();
            if(clips.size()!=1) throw new IllegalStateException("Unbalanced UI clips");
            if(!compositeStack.isEmpty()) throw new IllegalStateException("Unbalanced UI composition groups");
        } finally { restore(); }
    }
    private void restore() {
        if(!active) return;
        GL20.glUseProgram(savedProgram);
        if(OpenGlHelper.framebufferSupported) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,savedFramebuffer);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix();
        GL11.glPopClientAttrib(); GL11.glPopAttrib();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,savedBuffer);
        GL13.glActiveTexture(savedActiveTexture); GL13.glClientActiveTexture(savedClientTexture);
        GL11.glMatrixMode(savedMatrixMode);
        active=false; clips.clear(); compositeStack.clear(); batchShader=null; vertexCount=0; stagedFloats=0; vertices.clear();
    }
    private void requireFrame() {
        if(!active || owner!=Thread.currentThread()) throw new IllegalStateException("No frame on the render thread");
    }
    private float cornerSmoothing=UiCorners.SMOOTHING;
    public float cornerSmoothing(float value) {
        requireFrame();
        if(!Float.isFinite(value)||value<0||value>1) throw new IllegalArgumentException("Invalid corner smoothing");
        flush();float previous=cornerSmoothing;cornerSmoothing=value;return previous;
    }
    public void beginLayer(int rank) {
        requireFrame();
        if(rank<layer) throw new IllegalArgumentException("UI layers must follow painter order");
        if(rank!=layer) flush(); layer=rank;
    }
    /** Fades the finished group once, preserving overlapping elements and backdrop blur. */
    public void beginComposite(float opacity) {
        beginComposite(opacity,1);
    }
    /** Scales the completed group about the viewport centre without moving its background. */
    public void beginComposite(float opacity, float zoom) {
        requireFrame();
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1) throw new IllegalArgumentException("Invalid group opacity");
        if (!Float.isFinite(zoom) || zoom <= 0) throw new IllegalArgumentException("Invalid group scale");
        if (compositeStack.size() >= composites.length) throw new IllegalStateException("UI composition nesting limit");
        flush();
        int parent = OpenGlHelper.framebufferSupported ? GL11.glGetInteger(0x8CA6) : 0;
        UiComposite target = null;
        if ((opacity < 1 || zoom != 1) && OpenGlHelper.framebufferSupported && !compositionUnavailable) {
            target = composites[compositeStack.size()];
            try {
                if (compositeShader == null) compositeShader = new UiShader(UiShader.COMPOSITE);
                target.prepare(physicalWidth,physicalHeight);
                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,parent);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D,target.original);
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,0,0,physicalWidth,physicalHeight);
                if (zoom == 1) {
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D,target.color);
                    GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,0,0,physicalWidth,physicalHeight);
                }
                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,target.framebuffer);
                if (zoom != 1) {
                    // Prewarp the captured background so the final zoom leaves it stationary.
                    GL11.glDisable(GL11.GL_BLEND); GL11.glDisable(GL11.GL_SCISSOR_TEST);
                    use(imageShader,target.original);
                    GL20.glUseProgram(imageShader.id);
                    GL20.glUniform1i(imageShader.uniform("image"),0);
                    float inset=(1-zoom)/2;
                    quad(0,0,width,height,inset,1-inset,1-inset,inset,1,0,0,0,0xffffffff,0xffffffff);
                    flush(); GL11.glEnable(GL11.GL_BLEND); applyClip();
                }
            } catch (RuntimeException failure) {
                OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,parent);
                target.close(); target=null; compositionUnavailable=true;
                org.apache.logging.log4j.LogManager.getLogger("Myaulex-UI").warn("UI group fades unavailable; drawing directly",failure);
            }
        }
        compositeStack.push(new CompositeFrame(parent,clips.size(),opacity,zoom,target));
        batchShader=null; revision++;
    }
    public void endComposite() {
        requireFrame();
        if (compositeStack.isEmpty()) throw new IllegalStateException("No UI composition group");
        flush();
        CompositeFrame group = compositeStack.pop();
        if (clips.size()!=group.clipDepth()) throw new IllegalStateException("Unbalanced group clips");
        if (group.target()!=null) {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,group.parent());
            GL11.glDisable(GL11.GL_BLEND); GL11.glDisable(GL11.GL_SCISSOR_TEST);
            use(compositeShader,group.target().color);
            GL20.glUseProgram(compositeShader.id);
            GL20.glUniform1i(compositeShader.uniform("image"),0);
            GL20.glUniform1i(compositeShader.uniform("original"),1);
            GL20.glUniform1f(compositeShader.uniform("amount"),group.opacity());
            GL20.glUniform2f(compositeShader.uniform("viewport"),physicalWidth,physicalHeight);
            GL13.glActiveTexture(GL13.GL_TEXTURE1); GL11.glBindTexture(GL11.GL_TEXTURE_2D,group.target().original);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            float zoom=group.zoom();
            quad(width*(1-zoom)/2,height*(1-zoom)/2,width*zoom,height*zoom,0,1,1,0,0,0,0,0,0xffffffff,0xffffffff);
            flush();
            GL11.glEnable(GL11.GL_BLEND); applyClip();
        }
        batchShader=null; revision++;
    }

    public void pushClip(float x,float y,float w,float h) {
        pushRoundedClip(x,y,w,h,0);
    }
    public void pushRoundedClip(float x,float y,float w,float h,float radius) {
        requireFrame();
        UiRect rect = new UiRect(x,y,w,h);
        if (!Float.isFinite(radius) || radius < 0) throw new IllegalArgumentException("Invalid clip radius");
        radius = Math.min(radius,Math.min(w,h)/2);
        if (radius > 0 && clips.stream().filter(c -> c.radius() > 0).count() >= UiShader.MAX_ROUND_CLIPS)
            throw new IllegalStateException("Rounded UI clip nesting limit");
        flush(); clips.push(new Clip(clips.peek().bounds().intersect(rect),radius > 0 ? rect : null,radius)); applyClip();
    }
    public void popClip() {
        requireFrame();
        if(clips.size()==1) throw new IllegalStateException("Cannot pop root UI clip");
        flush(); clips.pop(); applyClip();
    }
    private void applyClip() {
        UiRect clip=clips.peek().bounds(); float sx=physicalWidth/width, sy=physicalHeight/height;
        int left=(int)Math.floor(clip.x()*sx), top=(int)Math.floor(clip.y()*sy);
        int right=(int)Math.ceil((clip.x()+clip.width())*sx), bottom=(int)Math.ceil((clip.y()+clip.height())*sy);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(left,physicalHeight-bottom,clip.empty()?0:Math.max(0,right-left),clip.empty()?0:Math.max(0,bottom-top));
        clipRevision++;
    }
    public void rect(float x,float y,float w,float h,float radius,int argb) { gradient(x,y,w,h,radius,argb,argb); }
    public void gradient(float x,float y,float w,float h,float radius,int top,int bottom) {
        shape(x,y,w,h,radius,0,top,bottom,0);
    }
    public void horizontalGradient(float x,float y,float w,float h,float radius,int left,int right) {
        requireFrame(); new UiRect(x,y,w,h);
        float fringe=Math.max(width/physicalWidth,height/physicalHeight);
        UiRect bounds=new UiRect(x-fringe,y-fringe,w+fringe*2,h+fringe*2);
        if(!Float.isFinite(radius)||radius<0) throw new IllegalArgumentException("Invalid corner radius");
        if(w<=0||h<=0||clips.peek().bounds().intersect(bounds).empty()||((left|right)>>>24)==0) return;
        // Swap local axes so the existing shape shader interpolates along the physical X axis.
        float hw=h/2,hh=w/2,r=Math.min(radius,Math.min(hw,hh));
        use(shapes,0); ensure(6);
        vertex(x-fringe,y-fringe,-hw-fringe,-hh-fringe,hw,hh,r,0,left,right);
        vertex(x+w+fringe,y-fringe,-hw-fringe,hh+fringe,hw,hh,r,0,left,right);
        vertex(x+w+fringe,y+h+fringe,hw+fringe,hh+fringe,hw,hh,r,0,left,right);
        vertex(x-fringe,y-fringe,-hw-fringe,-hh-fringe,hw,hh,r,0,left,right);
        vertex(x+w+fringe,y+h+fringe,hw+fringe,hh+fringe,hw,hh,r,0,left,right);
        vertex(x-fringe,y+h+fringe,hw+fringe,-hh-fringe,hw,hh,r,0,left,right); revision++;
    }

    /** Source pixels must remain immutable while cached; rotation is clockwise in screen coordinates. */
    public void image(BufferedImage source,float x,float y,float w,float h,float radians) {
        image(source,x,y,w,h,radians,1f);
    }
    /** Source pixels must remain immutable while cached; opacity is applied to premultiplied pixels. */
    public void image(BufferedImage source,float x,float y,float w,float h,float radians,float opacity) {
        image(source,x,y,w,h,radians,opacity,1);
    }
    /** Saturation is evaluated on the GPU without changing the cached image or its alpha. */
    public void image(BufferedImage source,float x,float y,float w,float h,float radians,float opacity,float saturation) {
        requireFrame(); Objects.requireNonNull(source,"image");
        new UiRect(x,y,w,h);
        if(!Float.isFinite(radians)) throw new IllegalArgumentException("Invalid image rotation");
        if(!Float.isFinite(opacity)) throw new IllegalArgumentException("Invalid image opacity");
        if(!Float.isFinite(saturation)) throw new IllegalArgumentException("Invalid image saturation");
        opacity=Math.max(0,Math.min(1,opacity));
        saturation=Math.max(0,Math.min(1,saturation));
        if(w<=0||h<=0) return;
        if(source.getWidth()>2046||source.getHeight()>2046) throw new IllegalArgumentException("UI image too large");
        if(opacity==0) return;
        ImageTexture texture=images.get(source);
        if(texture==null) {
            flush();
            int pixels=Math.multiplyExact(source.getWidth(),source.getHeight());
            int bytes=Math.multiplyExact(pixels,4);
            evictImages(bytes);
            if(imagePixels.length<pixels) imagePixels=new int[pixels];
            source.getRGB(0,0,source.getWidth(),source.getHeight(),imagePixels,0,source.getWidth());
            if(imageUpload==null||imageUpload.capacity()<bytes) imageUpload=BufferUtils.createByteBuffer(bytes);
            ByteBuffer upload=imageUpload; upload.clear();
            for(int i=0;i<pixels;i++) {
                int argb=imagePixels[i],alpha=argb>>>24;
                upload.put((byte)((((argb>>16)&255)*alpha+127)/255));
                upload.put((byte)((((argb>>8)&255)*alpha+127)/255));
                upload.put((byte)(((argb&255)*alpha+127)/255)).put((byte)alpha);
            }
            upload.flip(); int id=GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,id);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT,1); GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH,0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS,0); GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS,0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,source.getWidth(),source.getHeight(),0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,upload);
            texture=new ImageTexture(id,bytes); images.put(source,texture); imageBytes+=bytes; imageUploads++;
        }
        frameImages.add(source);
        use(imageShader,texture.texture()); ensure(6);
        float cos=(float)Math.cos(radians),sin=(float)Math.sin(radians),cx=x+w/2,cy=y+h/2;
        int tint=((int)(opacity*255+.5f)<<24)|0xffffff;
        int[] corners={0,1,2,0,2,3};
        for(int corner:corners) {
            float u=(corner==0||corner==3)?0:1,v=corner<2?0:1;
            float dx=(u-.5f)*w,dy=(v-.5f)*h;
            vertex(cx+dx*cos-dy*sin,cy+dx*sin+dy*cos,u,v,saturation,0,0,0,tint,tint);
        }
        revision++;
    }
    /** Draws a texture owned by Minecraft; the UI neither copies nor deletes it. */
    public void texture(int texture,float x,float y,float w,float h,float u0,float v0,float u1,float v1) {
        requireFrame();
        if(texture<=0||w<=0||h<=0) return;
        if(gameTextureShader==null) gameTextureShader=new UiShader(UiShader.GAME_TEXTURE);
        use(gameTextureShader,texture);
        quad(x,y,w,h,u0,v0,u1,v1,1,0,0,0,0xffffffff,0xffffffff);revision++;
    }
    /** LRU eviction that never touches a texture already drawn in this frame. */
    private void evictImages(int bytes) {
        while(!images.isEmpty()&&(imageBytes+bytes>IMAGE_CACHE_BYTES||images.size()>=IMAGE_CACHE_ENTRIES)) {
            BufferedImage victim=null;
            for(BufferedImage candidate:images.keySet()) if(!frameImages.contains(candidate)) { victim=candidate; break; }
            if(victim==null) return;
            ImageTexture old=images.remove(victim);
            GL11.glDeleteTextures(old.texture()); imageBytes-=old.bytes();
        }
    }
    /** Releases one immutable image after its owner has finished using it. */
    public void releaseImage(BufferedImage source) {
        if (active) throw new IllegalStateException("Cannot release an image inside a UI frame");
        if (owner != null && owner != Thread.currentThread()) throw new IllegalStateException("UI release requires render thread");
        ImageTexture old = images.remove(source);
        if (old != null) { GL11.glDeleteTextures(old.texture()); imageBytes -= old.bytes(); }
    }

    public int imageUploads() { return imageUploads; }
    /** Opposing corner highlights fade through the diagonal midpoint, like the popup design stroke. */
    public void highlightBorder(float x,float y,float w,float h,float radius,float stroke,int argb) {
        if(!Float.isFinite(stroke)||stroke<0) throw new IllegalArgumentException("Invalid border width");
        if(stroke==0) return;
        requireFrame();
        if(highlightBorder==null) highlightBorder=new UiShader(UiShader.HIGHLIGHT_BORDER);
        shape(highlightBorder,x,y,w,h,radius,stroke,argb,argb,0);
    }
    public void border(float x,float y,float w,float h,float radius,float stroke,int argb) {
        border(x,y,w,h,radius,stroke,argb,argb);
    }
    public void border(float x,float y,float w,float h,float radius,float stroke,int top,int bottom) {
        if(!Float.isFinite(stroke)||stroke<0) throw new IllegalArgumentException("Invalid border width");
        if(stroke==0) return;
        shape(x,y,w,h,radius,stroke,top,bottom,0);
    }
    public void shadow(float x,float y,float w,float h,float radius,float spread,float blur,float offsetX,float offsetY,int argb) {
        if(!Float.isFinite(spread)||!Float.isFinite(blur)||blur<0||!Float.isFinite(offsetX)||!Float.isFinite(offsetY))
            throw new IllegalArgumentException("Invalid shadow");
        float expandedW=Math.max(0,w+spread*2), expandedH=Math.max(0,h+spread*2);
        if(blur==0) shape(x-spread+offsetX,y-spread+offsetY,expandedW,expandedH,Math.max(0,radius+spread),0,argb,argb,0);
        else shape(x-spread+offsetX,y-spread+offsetY,expandedW,expandedH,Math.max(0,radius+spread),-blur,argb,argb,blur*3);
    }
    private void shape(float x,float y,float w,float h,float radius,float stroke,int top,int bottom,float margin) {
        shape(shapes,x,y,w,h,radius,stroke,top,bottom,margin);
    }
    private void shape(UiShader shader,float x,float y,float w,float h,float radius,float stroke,int top,int bottom,float margin) {
        requireFrame(); new UiRect(x,y,w,h);
        // The SDF needs fragments just outside its boundary to antialias fractional physical pixels.
        margin=Math.max(margin,Math.max(width/physicalWidth,height/physicalHeight));
        UiRect bounds=new UiRect(x-margin,y-margin,w+margin*2,h+margin*2);
        if(!Float.isFinite(radius)||radius<0) throw new IllegalArgumentException("Invalid corner radius");
        if(w<=0||h<=0||clips.peek().bounds().intersect(bounds).empty()||((top|bottom)>>>24)==0) return;
        use(shader,0);
        float hw=w/2, hh=h/2, r=Math.min(radius,Math.min(hw,hh));
        quad(x-margin,y-margin,w+margin*2,h+margin*2,-hw-margin,-hh-margin,hw+margin,hh+margin,hw,hh,r,stroke,top,bottom);
        revision++;
    }
    public void line(float x1,float y1,float x2,float y2,float stroke,int argb) {
        requireFrame();
        if(!Float.isFinite(x1)||!Float.isFinite(y1)||!Float.isFinite(x2)||!Float.isFinite(y2)||!Float.isFinite(stroke)||stroke<0)
            throw new IllegalArgumentException("Invalid line");
        if(stroke==0||(argb>>>24)==0) return;
        float dx=x2-x1,dy=y2-y1,len=(float)Math.hypot(dx,dy),hw=(len+stroke)/2,hh=stroke/2;
        float fringe=Math.max(width/physicalWidth,height/physicalHeight);
        float cos=len==0?1:dx/len,sin=len==0?0:dy/len,cx=(x1+x2)/2,cy=(y1+y2)/2;
        use(shapes,0); ensure(6);
        int[] corners={0,1,2,0,2,3};
        for(int corner:corners) {
            float lx=(corner==0||corner==3)?-hw-fringe:hw+fringe, ly=corner<2?-hh-fringe:hh+fringe;
            vertex(cx+lx*cos-ly*sin,cy+lx*sin+ly*cos,lx,ly,hw,hh,hh,0,argb,argb);
        }
        revision++;
    }
    /** Whole-raster placement on physical pixels; shaping and grayscale coverage stay unchanged. */
    public void text(String value,float x,float baselineY,TextEngine.Style style,int argb) {
        text(value,x,baselineY,style,argb,argb,true);
    }
    public void textGradient(String value,float x,float baselineY,TextEngine.Style style,int top,int bottom) {
        text(value,x,baselineY,style,top,bottom,true);
    }
    /** Unsnapped placement for the Renderer Lab comparison. */
    public void textFractional(String value,float x,float baselineY,TextEngine.Style style,int argb) {
        text(value,x,baselineY,style,argb,argb,false);
    }
    private void text(String value,float x,float baselineY,TextEngine.Style style,int argb,int bottom,boolean pixelAligned) {
        requireFrame();
        if(pixelAligned && (!Float.isFinite(x) || !Float.isFinite(baselineY)))
            throw new IllegalArgumentException("Invalid text position");
        if(value.isEmpty()||((argb|bottom)>>>24)==0) return;
        UiRect clip=clips.peek().bounds();
        if(!value.contains("\n") && (baselineY+style.size()*2<clip.y()
                ||baselineY-style.size()*2>clip.y()+clip.height()||x-style.size()*2>clip.x()+clip.width())) return;
        TextEngine.Bitmap bitmap=fonts().rasterize(value,style,scale);
        missingGlyphs.addAll(text.missingGlyphs());
        TextKey key=new TextKey(value,style,scale,text.resourceGeneration());
        float left=x-bitmap.originX()/scale, top=baselineY-bitmap.baseline()/scale;
        if(pixelAligned) {
            float scaleX=physicalWidth/width;
            left=Math.round(left*scaleX)/scaleX;
            top=Math.round(top*scale)/scale;
        }
        if(clip.intersect(new UiRect(left,top,bitmap.width()/scale,bitmap.height()/scale)).empty()) return;
        if(bitmap.width()<=UiMaskAtlas.SIZE-2 && bitmap.height()<=UiMaskAtlas.SIZE-2) {
            UiMaskAtlas.Mask mask=atlas.get(key);
            if(mask==null) { flush(); mask=atlas.put(key,bitmap.image()); }
            drawMask(mask,left,top,bitmap.width()/scale,bitmap.height()/scale,argb,bottom);
        } else {
            // Tile the already-shaped raster; overlap texels preserve filtering without splitting text clusters.
            int limit=UiMaskAtlas.SIZE-4;
            for(int ty=0;ty<bitmap.height();ty+=limit) for(int tx=0;tx<bitmap.width();tx+=limit) {
                int tw=Math.min(limit,bitmap.width()-tx),th=Math.min(limit,bitmap.height()-ty);
                float tileX=left+tx/scale,tileY=top+ty/scale;
                if(clip.intersect(new UiRect(tileX,tileY,tw/scale,th/scale)).empty()) continue;
                TileKey tileKey=new TileKey(key,tx,ty); UiMaskAtlas.Mask mask=atlas.get(tileKey);
                if(mask==null) {
                    BufferedImage tile=new BufferedImage(tw+2,th+2,BufferedImage.TYPE_INT_ARGB);
                    for(int py=0;py<th+2;py++) for(int px=0;px<tw+2;px++) {
                        int sourceX=tx+px-1,sourceY=ty+py-1;
                        if(sourceX>=0 && sourceX<bitmap.width() && sourceY>=0 && sourceY<bitmap.height())
                            tile.setRGB(px,py,bitmap.image().getRGB(sourceX,sourceY));
                    }
                    flush(); mask=atlas.put(tileKey,tile);
                }
                use(masks,mask.page().texture);
                maskQuad(tileX,tileY,tw/scale,th/scale,(mask.x()+1f)/UiMaskAtlas.SIZE,(mask.y()+1f)/UiMaskAtlas.SIZE,
                        (mask.x()+1f+tw)/UiMaskAtlas.SIZE,(mask.y()+1f+th)/UiMaskAtlas.SIZE,
                        mixColor(argb,bottom,ty/(float)bitmap.height()),mixColor(argb,bottom,(ty+th)/(float)bitmap.height()));
                revision++;
            }
        }
    }
    /** Blurs actual shaped glyph coverage, cached in the same bounded mask atlas as text. */
    public void textShadow(String value,float x,float baselineY,TextEngine.Style style,float sigma,int argb) {
        requireFrame();
        if (!Float.isFinite(x) || !Float.isFinite(baselineY) || !Float.isFinite(sigma) || sigma <= 0)
            throw new IllegalArgumentException("Invalid text shadow");
        if (value.isEmpty() || (argb >>> 24) == 0) return;
        TextEngine.Bitmap bitmap = fonts().rasterize(value,style,scale);
        float pixels = Math.min(64,sigma*scale);
        int padding = (int)Math.ceil(3*pixels);
        // shortcut: skip decorative glow beyond one atlas page; oversized foreground text still tiles.
        if (bitmap.width()+padding*2 > 2046 || bitmap.height()+padding*2 > 2046) return;
        TextShadowKey key = new TextShadowKey(new TextKey(value,style,scale,text.resourceGeneration()),pixels);
        UiMaskAtlas.Mask mask = atlas.get(key);
        if (mask == null) { flush(); mask = atlas.put(key,UiMasks.shadow(bitmap.image(),0,pixels)); }
        // Match the foreground's snapped origin before adding the shadow's transparent padding.
        float scaleX=physicalWidth/width;
        float left=Math.round((x-bitmap.originX()/scale)*scaleX)/scaleX-padding/scale;
        float top=Math.round((baselineY-bitmap.baseline()/scale)*scale)/scale-padding/scale;
        drawMask(mask,left,top,mask.width()/scale,mask.height()/scale,argb);
    }

    public float textWidth(String value,TextEngine.Style style) {
        float pixelScale=active?scale:1;
        return fonts().measure(value,style,pixelScale)/pixelScale;
    }
    private TextEngine fonts() {
        if(text==null) text=new TextEngine();
        return text;
    }
    public void registerFont(String id, byte[] bytes) {
        if(active) throw new IllegalStateException("Cannot replace fonts inside a UI frame");
        if(owner!=null && owner!=Thread.currentThread()) throw new IllegalStateException("Font changes require render thread");
        fonts().registerFont(id,bytes);
    }
    public void icon(float x,float y,float size,int argb,boolean shadow) {
        requireFrame();
        int pixels=Math.max(1,Math.round(size*scale));
        IconKey key=new IconKey(pixels,false); UiMaskAtlas.Mask icon=atlas.get(key);
        if(icon==null) {flush(); icon=atlas.put(key,UiMasks.exitIcon(pixels));}
        if(shadow) {
            IconKey shadowKey=new IconKey(pixels,true); UiMaskAtlas.Mask mask=atlas.get(shadowKey);
            int spread=Math.max(1,Math.round(scale)), radius=(int)Math.ceil(3*scale*3), padding=spread+radius;
            if(mask==null) {flush(); mask=atlas.put(shadowKey,UiMasks.shadow(UiMasks.exitIcon(pixels),spread,scale*3));}
            drawMask(mask,x-(2+padding)/scale,y-(2+padding)/scale+2,mask.width()/scale,mask.height()/scale,0x99000000);
            // Shadow allocation can evict the icon's page; retrieve its generation again before drawing.
            icon=atlas.get(key);
            if(icon==null) {flush(); icon=atlas.put(key,UiMasks.exitIcon(pixels));}
        }
        drawMask(icon,x-2/scale,y-2/scale,icon.width()/scale,icon.height()/scale,argb);
    }
    /**
     * Blurred silhouette behind an image, offset in the same units as its destination rect.
     * The source must stay the same instance while the mask atlas caches it.
     */
    public void imageShadow(BufferedImage source,float x,float y,float w,float h,float sigma,float offsetX,float offsetY,int argb) {
        requireFrame(); Objects.requireNonNull(source,"image");
        if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(w)||!Float.isFinite(h)
                ||!Float.isFinite(sigma)||sigma<=0||!Float.isFinite(offsetX)||!Float.isFinite(offsetY))
            throw new IllegalArgumentException("Invalid image shadow");
        if(w<=0||h<=0||(argb>>>24)==0) return;
        float unitX=w/source.getWidth(), unitY=h/source.getHeight();
        // The mask is rasterized at source resolution, so its blur is converted before scaling it back up.
        float sourceSigma=Math.min(64,Math.max(.5f,sigma/((unitX+unitY)/2)));
        ImageShadowKey key=new ImageShadowKey(source,sourceSigma);
        UiMaskAtlas.Mask mask=atlas.get(key);
        if(mask==null) {
            try { flush(); mask=atlas.put(key,UiMasks.shadow(source,0,sourceSigma)); }
            catch(IllegalArgumentException tooLarge) { return; }
        }
        float paddingX=(mask.width()-source.getWidth())/2f, paddingY=(mask.height()-source.getHeight())/2f;
        drawMask(mask,x+offsetX-paddingX*unitX,y+offsetY-paddingY*unitY,
                mask.width()*unitX,mask.height()*unitY,argb);
    }
    private void drawMask(UiMaskAtlas.Mask mask,float x,float y,float w,float h,int argb) {
        drawMask(mask,x,y,w,h,argb,argb);
    }
    private void drawMask(UiMaskAtlas.Mask mask,float x,float y,float w,float h,int top,int bottom) {
        if(clips.peek().bounds().intersect(new UiRect(x,y,w,h)).empty()) return;
        use(masks,mask.page().texture);
        float atlasSize=UiMaskAtlas.SIZE;
        maskQuad(x,y,w,h,mask.x()/atlasSize,mask.y()/atlasSize,(mask.x()+mask.width())/atlasSize,(mask.y()+mask.height())/atlasSize,top,bottom);
        revision++;
    }
    private void maskQuad(float x,float y,float w,float h,float u0,float v0,float u1,float v1,int top,int bottom) {
        ensure(6);
        vertex(x,y,u0,v0,0,0,0,0,top,top);vertex(x+w,y,u1,v0,0,0,0,0,top,top);
        vertex(x+w,y+h,u1,v1,0,0,0,0,bottom,bottom);vertex(x,y,u0,v0,0,0,0,0,top,top);
        vertex(x+w,y+h,u1,v1,0,0,0,0,bottom,bottom);vertex(x,y+h,u0,v1,0,0,0,0,bottom,bottom);
    }
    private static int mixColor(int a,int b,float t) {
        int result=0;for(int shift=0;shift<=24;shift+=8)result|=Math.round(((a>>>shift)&255)*(1-t)+((b>>>shift)&255)*t)<<shift;
        return result;
    }
    /** Figma effect radius is twice Gaussian sigma, in logical UI points. */
    public void blurPoints(UiRect rect, float corner, float effectRadius) {
        blurPoints(rect, corner, effectRadius, null);
    }
    public void blurMaskPoints(BufferedImage coverage, UiRect rect, float effectRadius) {
        Objects.requireNonNull(coverage,"coverage");
        blurPoints(rect, 0, effectRadius, coverage);
    }
    private void blurPoints(UiRect rect, float corner, float effectRadius, BufferedImage coverage) {
        requireFrame();
        if(!Float.isFinite(effectRadius)||effectRadius<0) throw new IllegalArgumentException("Invalid blur radius");
        if(effectRadius==0||rect.empty()||blurred==null) return;
        flush();
        if(gaussian==null) gaussian=new UiShader(UiShader.GAUSSIAN);
        float sigmaX=effectRadius*.5f*physicalWidth/width,sigmaY=effectRadius*.5f*physicalHeight/height;
        int levels=0;
        while(Math.max(sigmaX,sigmaY)/(1<<levels)>5&&levels<5) levels++;
        int coarseWidth=Math.max(1,physicalWidth>>levels),coarseHeight=Math.max(1,physicalHeight>>levels);
        int target=OpenGlHelper.framebufferSupported?GL11.glGetInteger(0x8CA6):0;
        UiBackdrop scratch=pointScratch[levels];
        try {
            pointBackdrop.prepare(physicalWidth,physicalHeight,levels);
            scratch.prepare(coarseWidth,coarseHeight,0);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,target);
            pointBackdrop.capture(revision);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);GL11.glDisable(GL11.GL_BLEND);
            // Prefilter before reducing resolution; sparse full-size taps leave a visible comb.
            for(int i=1;i<=levels;i++) pass(pointBackdrop,down,i==1?pointBackdrop.source():pointBackdrop.texture(i-1),i,
                    Math.max(1,physicalWidth>>(i-1)),Math.max(1,physicalHeight>>(i-1)));
            gaussianPass(scratch,levels==0?pointBackdrop.source():pointBackdrop.texture(levels),0,
                    1f/coarseWidth,0,effectRadius*.5f*coarseWidth/width);
            gaussianPass(pointBackdrop,scratch.texture(0),levels,
                    0,1f/coarseHeight,effectRadius*.5f*coarseHeight/height);
            for(int i=levels-1;i>=0;i--) pass(pointBackdrop,up,pointBackdrop.texture(i+1),i,
                    Math.max(1,physicalWidth>>(i+1)),Math.max(1,physicalHeight>>(i+1)));
        } finally {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,target);
            GL11.glViewport(0,0,physicalWidth,physicalHeight);GL11.glEnable(GL11.GL_BLEND);applyClip();batchShader=null;
        }
        if(coverage!=null) {
            drawBackdropMask(coverage,rect.x(),rect.y(),rect.width(),rect.height(),pointBackdrop,1);
            return;
        }
        use(blurred,pointBackdrop.texture(0));GL20.glUseProgram(blurred.id);
        GL20.glUniform1i(blurred.uniform("image"),0);GL20.glUniform1i(blurred.uniform("original"),1);
        GL20.glUniform2f(blurred.uniform("viewport"),physicalWidth,physicalHeight);
        GL20.glUniform1f(blurred.uniform("amount"),1);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);GL11.glBindTexture(GL11.GL_TEXTURE_2D,pointBackdrop.source());GL13.glActiveTexture(GL13.GL_TEXTURE0);
        float w=rect.width(),h=rect.height();
        quad(rect.x(),rect.y(),w,h,-w/2,-h/2,w/2,h/2,w/2,h/2,corner,0,0xffffffff,0xffffffff);
        flush();batchShader=null;revision++;
    }
    private void gaussianPass(UiBackdrop destination,int texture,int level,float dx,float dy,float sigma) {
        destination.bind(level);use(gaussian,texture);GL20.glUseProgram(gaussian.id);
        GL20.glUniform1i(gaussian.uniform("image"),0);GL20.glUniform2f(gaussian.uniform("texelStep"),dx,dy);
        GL20.glUniform1f(gaussian.uniform("sigma"),Math.max(.001f,sigma));
        quad(0,0,width,height,0,1,1,0,0,0,0,0,0xffffffff,0xffffffff);flush();batchShader=null;blurPasses++;
    }

    private final UiBackdrop pointBackdrop=new UiBackdrop();
    private final UiBackdrop[] pointScratch={new UiBackdrop(),new UiBackdrop(),new UiBackdrop(),new UiBackdrop(),new UiBackdrop(),new UiBackdrop()};
    private UiShader gaussian,gameTextureShader;
    public void blur(float x,float y,float w,float h,float radius,int levels,float mix) {
        requireFrame();
        if(!Float.isFinite(mix)||!Float.isFinite(radius)||radius<0) throw new IllegalArgumentException("Invalid backdrop blur");
        if(mix<=0||w<=0||h<=0||clips.peek().bounds().intersect(new UiRect(x,y,w,h)).empty()) return;
        if(blurred==null) return;
        levels=Math.max(1,Math.min(5,levels)); mix=Math.min(1,mix); flush();
        prepareBackdrop(levels);
        use(blurred,backdrop.texture(0));
        GL20.glUseProgram(blurred.id);
        GL20.glUniform1i(blurred.uniform("image"),0); GL20.glUniform1i(blurred.uniform("original"),1);
        GL20.glUniform2f(blurred.uniform("viewport"),physicalWidth,physicalHeight);
        GL20.glUniform1f(blurred.uniform("amount"),mix);
        GL13.glActiveTexture(GL13.GL_TEXTURE1); GL11.glBindTexture(GL11.GL_TEXTURE_2D,backdrop.source());
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        quad(x,y,w,h,-w/2,-h/2,w/2,h/2,w/2,h/2,Math.min(radius,Math.min(w,h)/2),0,0xffffffff,0xffffffff);
        flush(); batchShader=null; revision++;
    }
    /**
     * Backdrop blur confined to a coverage mask; pixels outside the mask keep the composition.
     * The image must stay the same instance while it is cached by the mask atlas.
     */
    public void blurMask(BufferedImage coverage,float x,float y,float w,float h,int levels,float mix) {
        requireFrame(); Objects.requireNonNull(coverage,"coverage");
        if(blurred==null) return;
        if(!Float.isFinite(mix)||mix<=0) return;
        if(w<=0||h<=0||clips.peek().bounds().intersect(new UiRect(x,y,w,h)).empty()) return;
        levels=Math.max(1,Math.min(5,levels)); mix=Math.min(1,mix); flush();
        prepareBackdrop(levels);
        drawBackdropMask(coverage,x,y,w,h,backdrop,mix);
    }
    private void drawBackdropMask(BufferedImage coverage,float x,float y,float w,float h,UiBackdrop source,float mix) {
        if(maskedBackdrop==null) maskedBackdrop=new UiShader(UiShader.MASKED_BACKDROP);
        UiMaskAtlas.Mask mask=atlas.get(coverage);
        if(mask==null) {flush(); mask=atlas.put(coverage,coverage);}
        use(maskedBackdrop,source.texture(0));
        GL20.glUseProgram(maskedBackdrop.id);
        GL20.glUniform1i(maskedBackdrop.uniform("image"),0);
        GL20.glUniform1i(maskedBackdrop.uniform("original"),1);
        GL20.glUniform1i(maskedBackdrop.uniform("mask"),2);
        GL20.glUniform2f(maskedBackdrop.uniform("viewport"),physicalWidth,physicalHeight);
        GL20.glUniform1f(maskedBackdrop.uniform("amount"),mix);
        GL13.glActiveTexture(GL13.GL_TEXTURE1); GL11.glBindTexture(GL11.GL_TEXTURE_2D,source.source());
        GL13.glActiveTexture(GL13.GL_TEXTURE2); GL11.glBindTexture(GL11.GL_TEXTURE_2D,mask.page().texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        float atlasSize=UiMaskAtlas.SIZE;
        quad(x,y,w,h,mask.x()/atlasSize,mask.y()/atlasSize,(mask.x()+mask.width())/atlasSize,
                (mask.y()+mask.height())/atlasSize,0,0,0,0,0xffffffff,0xffffffff);
        flush(); batchShader=null; revision++;
    }
    /** Fills an arbitrary coverage mask with a tint; the image must stay immutable while cached. */
    public void fillMask(BufferedImage coverage,float x,float y,float w,float h,int argb) {
        requireFrame(); Objects.requireNonNull(coverage,"coverage");
        if(w<=0||h<=0||(argb>>>24)==0) return;
        if(clips.peek().bounds().intersect(new UiRect(x,y,w,h)).empty()) return;
        UiMaskAtlas.Mask mask=atlas.get(coverage);
        if(mask==null) {flush(); mask=atlas.put(coverage,coverage);}
        drawMask(mask,x,y,w,h,argb);
    }
    private void prepareBackdrop(int levels) {
        if(backdrop.matches(physicalWidth,physicalHeight,levels,revision)) return;
        int target=OpenGlHelper.framebufferSupported?GL11.glGetInteger(0x8CA6):0;
        try {
            backdrop.prepare(physicalWidth,physicalHeight,levels);
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,target);
            backdrop.capture(revision);
            GL11.glDisable(GL11.GL_SCISSOR_TEST); GL11.glDisable(GL11.GL_BLEND);
            for(int i=1;i<=levels;i++) pass(down,i==1?backdrop.source():backdrop.texture(i-1),i,Math.max(1,physicalWidth>>(i-1)),Math.max(1,physicalHeight>>(i-1)));
            for(int i=levels-1;i>=0;i--) pass(up,backdrop.texture(i+1),i,Math.max(1,physicalWidth>>(i+1)),Math.max(1,physicalHeight>>(i+1)));
        } finally {
            OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER,target);
            GL11.glViewport(0,0,physicalWidth,physicalHeight); GL11.glEnable(GL11.GL_BLEND); applyClip();
            batchShader=null;
        }
    }
    private void pass(UiShader shader,int input,int level,int inputWidth,int inputHeight) {
        pass(backdrop,shader,input,level,inputWidth,inputHeight);
    }
    private void pass(UiBackdrop destination,UiShader shader,int input,int level,int inputWidth,int inputHeight) {
        destination.bind(level); use(shader,input); GL20.glUseProgram(shader.id);
        GL20.glUniform1i(shader.uniform("image"),0); GL20.glUniform2f(shader.uniform("texel"),1f/inputWidth,1f/inputHeight);
        quad(0,0,width,height,0,1,1,0,0,0,0,0,0xffffffff,0xffffffff); flush(); batchShader=null; blurPasses++;
    }
    private void use(UiShader shader,int texture) {
        if(batchShader!=shader||batchTexture!=texture) { flush(); batchShader=shader; batchTexture=texture; }
    }
    private void ensure(int count) { if(stagedFloats+STRIDE*count>staged.length) flush(); }
    private void quad(float x,float y,float w,float h,float u0,float v0,float u1,float v1,float hw,float hh,float radius,float stroke,int top,int bottom) {
        ensure(6);
        vertex(x,y,u0,v0,hw,hh,radius,stroke,top,bottom);
        vertex(x+w,y,u1,v0,hw,hh,radius,stroke,top,bottom);
        vertex(x+w,y+h,u1,v1,hw,hh,radius,stroke,top,bottom);
        vertex(x,y,u0,v0,hw,hh,radius,stroke,top,bottom);
        vertex(x+w,y+h,u1,v1,hw,hh,radius,stroke,top,bottom);
        vertex(x,y+h,u0,v1,hw,hh,radius,stroke,top,bottom);
    }
    private void vertex(float x,float y,float u,float v,float hw,float hh,float radius,float stroke,int top,int bottom) {
        float[] out=staged; int index=stagedFloats;
        out[index]=x; out[index+1]=y; out[index+2]=u; out[index+3]=v; color(out,index+4,top);
        out[index+8]=hw; out[index+9]=hh; out[index+10]=radius; out[index+11]=stroke; color(out,index+12,bottom);
        stagedFloats+=STRIDE; vertexCount++;
    }
    private void color(float[] out,int offset,int argb) {
        float a=(argb>>>24)/255f;
        out[offset]=((argb>>16)&255)/255f*a; out[offset+1]=((argb>>8)&255)/255f*a;
        out[offset+2]=(argb&255)/255f*a; out[offset+3]=a;
    }
    private void flush() {
        if(vertexCount==0) return;
        GL20.glUseProgram(batchShader.id);
        if(batchShader.cornerSmoothing>=0)
            GL20.glUniform1f(batchShader.cornerSmoothing,cornerSmoothing);
        applyShaderClip(batchShader);
        GL13.glActiveTexture(GL13.GL_TEXTURE0); GL11.glBindTexture(GL11.GL_TEXTURE_2D,batchTexture);
        vertices.clear(); vertices.put(staged,0,stagedFloats); vertices.flip();
        vertices.position(0); GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY); GL11.glVertexPointer(2,GL11.GL_FLOAT,STRIDE*4,vertices);
        vertices.position(4); GL11.glEnableClientState(GL11.GL_COLOR_ARRAY); GL11.glColorPointer(4,GL11.GL_FLOAT,STRIDE*4,vertices);
        for(int i=0;i<3;i++) {
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0+i);
            vertices.position(i==0?2:i==1?8:12); GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY); GL11.glTexCoordPointer(i==0?2:4,GL11.GL_FLOAT,STRIDE*4,vertices);
        }
        GL11.glDrawArrays(GL11.GL_TRIANGLES,0,vertexCount);
        myau.benchmark.BenchmarkRecorder.getInstance().recordDraw(); submissions++;
        vertices.clear(); vertexCount=0; stagedFloats=0;
    }
    private void applyShaderClip(UiShader shader) {
        if (shader.clipCount < 0 || shader.clipRevision == clipRevision) return;
        clipBoxes.clear(); clipRadii.clear();
        if (clips.size() > 1) {
            putClip(clips.peek().bounds(),0);
            for (Clip clip : clips) if (clip.radius() > 0) putClip(clip.rounded(),clip.radius());
        }
        int count=clipRadii.position();
        clipBoxes.flip(); clipRadii.flip();
        GL20.glUniform1i(shader.clipCount,count);
        if (count > 0) {
            GL20.glUniform4fv(shader.clipBoxes,clipBoxes); GL20.glUniform1fv(shader.clipRadii,clipRadii);
            GL20.glUniform3f(shader.clipTransform,width/physicalWidth,height/physicalHeight,height);
        }
        shader.clipRevision=clipRevision;
    }
    private void putClip(UiRect rect,float radius) {
        clipBoxes.put(rect.x()+rect.width()/2).put(rect.y()+rect.height()/2).put(rect.width()/2).put(rect.height()/2);
        clipRadii.put(radius);
    }
    public String status() {
        if(failure!=null) return "Renderer unavailable: "+failure;
        String coverage=missingGlyphs.isEmpty()?"No uncovered glyphs in drawn text":"Uncovered "+missingGlyphs.stream().limit(8)
                .map(cp->String.format(java.util.Locale.ROOT,"U+%04X",cp)).collect(java.util.stream.Collectors.joining(","));
        return coverage+" | "+(shapes==null?"Graphics pending":"OpenGL 2.0 / premultiplied alpha")
                +" | "+(text==null?"Native text pending":"HarfBuzz / FreeType")+(blurred==null?" | blur unavailable":"");
    }
    public String stats() { return "draws "+submissions+" | blur passes "+blurPasses+" | alpha atlas "+atlas.pageCount()+"/4 pages | uploads "+atlas.uploads(); }
    public int compositionTargets() { return (int)java.util.Arrays.stream(composites).filter(t -> t.framebuffer != 0).count(); }
    public int compositionAllocations() { return java.util.Arrays.stream(composites).mapToInt(t -> t.allocations).sum(); }
    public int maskUploads() { return atlas.uploads(); }
    public void invalidateResources() {
        if(active) throw new IllegalStateException("Cannot invalidate resources inside a UI frame");
        if(owner!=null && owner!=Thread.currentThread()) throw new IllegalStateException("UI invalidation requires render thread");
        if(shapes!=null) disposeGraphics();
        if(text!=null) {text.close();text=null;}
        failure=null;
    }
    public void resized() {
        if(active) throw new IllegalStateException("Cannot resize resources inside a UI frame");
        if(owner!=null && owner!=Thread.currentThread()) throw new IllegalStateException("UI resize requires render thread");
        if(shapes!=null) { backdrop.close(); pointBackdrop.close(); for (UiBackdrop scratch : pointScratch) scratch.close(); for (UiComposite target : composites) target.close(); }
    }
    private void disposeGraphics() {
        atlas.close(); backdrop.close(); pointBackdrop.close(); for (UiBackdrop scratch : pointScratch) scratch.close();
        for (UiComposite target : composites) target.close();
        if (compositeShader!=null) { compositeShader.close(); compositeShader=null; }
        compositionUnavailable=false;
        for(ImageTexture image:images.values()) GL11.glDeleteTextures(image.texture());
        images.clear(); imageBytes=0;
        frameImages.clear(); imagePixels=new int[0]; imageUpload=null;
        for(UiShader shader:new UiShader[]{shapes,masks,imageShader,down,up,blurred,maskedBackdrop,highlightBorder,gaussian,gameTextureShader}) if(shader!=null) shader.close();
        shapes=masks=imageShader=down=up=blurred=maskedBackdrop=highlightBorder=gaussian=gameTextureShader=null;
    }
    @Override public void close() {
        if(active) {try {flush();} finally {restore();}}
        invalidateResources();
        while(surfaceDepth>0) leaveSurface();
        owner=null;
    }
}
