package myau.render.ui;

import org.lwjgl.opengl.GL20;

final class UiShader implements AutoCloseable {
    static final int MAX_ROUND_CLIPS = 8;
    /** Mirrors UiCorners: 0 is a circular corner, 0.6 the iOS-style continuous curve. */
    private static final String CORNERS = """
            uniform float cornerSmoothing;
            float cornerDistance(vec2 q, vec2 extent, float radius) {
                vec2 a = max(q, 0.0);
                // Inside the straight edges the corner arc is a full radius away; the straight
                // portion's own negative distance is added by the caller.
                if (a.x <= 0.0 && a.y <= 0.0) return -radius;
                float limit = min(extent.x, extent.y);
                float fill = limit > 0.0 ? clamp(radius / limit, 0.0, 1.0) : 1.0;
                float smoothing = clamp(cornerSmoothing, 0.0, 1.0) * (1.0 - smoothstep(0.5, 1.0, fill));
                if (smoothing <= 0.0) return length(a) - radius;
                float n = 2.0 + 3.0 * smoothing;
                float axn = pow(a.x, n), ayn = pow(a.y, n);
                float span = pow(axn + ayn, 1.0 / n);
                float slope = length(vec2(axn / max(a.x, 1.0e-6), ayn / max(a.y, 1.0e-6)));
                // Normalizing by the curve's gradient keeps AA and border widths metric.
                return (span - radius) / max(span * slope / max(axn + ayn, 1.0e-6), 1.0e-4);
            }
            """;
    private static final String CLIP = """
            uniform vec4 clipBoxes[9];
            uniform float clipRadii[9];
            uniform int clipCount;
            uniform vec3 clipTransform;
            float clipCoverage() {
                if (clipCount == 0) return 1.0;
                vec2 p = vec2(gl_FragCoord.x * clipTransform.x,
                    clipTransform.z - gl_FragCoord.y * clipTransform.y);
                float distance = -1.0e20;
                for (int i=0; i<9; i++) {
                    if (i>=clipCount) break;
                    vec2 q = abs(p - clipBoxes[i].xy) - clipBoxes[i].zw + clipRadii[i];
                    float d = cornerDistance(q, clipBoxes[i].zw, clipRadii[i]) + min(max(q.x,q.y),0.0);
                    distance = max(distance,d);
                }
                float aa = max(fwidth(distance),0.0001);
                return 1.0-smoothstep(-aa*0.5,aa*0.5,distance);
            }
            """;
    private static final String VERTEX = """
            #version 120
            varying vec2 point;
            varying vec4 shape;
            varying vec4 tint;
            varying vec4 bottom;
            void main() {
                gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
                point = gl_MultiTexCoord0.xy;
                shape = gl_MultiTexCoord1;
                bottom = gl_MultiTexCoord2;
                tint = gl_Color;
            }
            """;
    static final String SHAPE = """
            #version 120
            varying vec2 point;
            varying vec4 shape;
            varying vec4 tint;
            varying vec4 bottom;
            float erfApprox(float x) {
                float a = abs(x); float t = 1.0 / (1.0 + 0.3275911 * a);
                float v = 1.0 - (((((1.061405429*t-1.453152027)*t)+1.421413741)*t-0.284496736)*t+0.254829592)*t*exp(-a*a);
                return sign(x)*v;
            }
            void main() {
                vec2 q = abs(point) - shape.xy + shape.z;
                float d = cornerDistance(q, shape.xy, shape.z) + min(max(q.x,q.y),0.0);
                float aa = max(fwidth(d), 0.0001);
                float coverage;
                if (shape.w < 0.0) coverage = 0.5 * (1.0 - erfApprox(d / (-shape.w * 1.41421356)));
                else {
                    coverage = 1.0 - smoothstep(-aa*0.5, aa*0.5, d);
                    if (shape.w > 0.0) coverage *= smoothstep(-shape.w-aa*0.5,-shape.w+aa*0.5,d);
                }
                vec4 color = mix(tint,bottom,clamp((point.y+shape.y)/(2.0*max(shape.y,0.001)),0.0,1.0));
            gl_FragColor = color * coverage * clipCoverage();
            }
            """;
    static final String HIGHLIGHT_BORDER = SHAPE.replace(
            "gl_FragColor = color * coverage * clipCoverage();",
            """
            float diagonal = (point.x * shape.x + point.y * shape.y) /
                max(dot(shape.xy,shape.xy),0.0001);
            float highlight = smoothstep(0.15,0.8,abs(diagonal));
            gl_FragColor = color * coverage * clipCoverage() * highlight;
            """);
    static final String MASK = """
            #version 120
            uniform sampler2D image;
            varying vec2 point;
            varying vec4 tint;
            void main() { gl_FragColor = tint * texture2D(image,point).a * clipCoverage(); }
            """;
    static final String IMAGE = """
            #version 120
            uniform sampler2D image;
            varying vec2 point;
            varying vec4 tint;
            varying vec4 shape;
            void main() {
                vec4 pixel = texture2D(image,point);
                float gray = dot(pixel.rgb,vec3(0.2126,0.7152,0.0722));
                pixel.rgb = mix(vec3(gray),pixel.rgb,shape.x);
                gl_FragColor = tint * pixel * clipCoverage();
            }
            """;
    static final String GAME_TEXTURE = IMAGE.replace("tint * pixel * clipCoverage()",
            "tint * vec4(pixel.rgb * pixel.a, pixel.a) * clipCoverage()");
    static final String GAUSSIAN = """
            #version 120
            uniform sampler2D image;
            uniform vec2 texelStep;
            uniform float sigma;
            varying vec2 point;
            void main() {
                vec4 color=vec4(0.0); float total=0.0;
                for(int i=-32;i<=32;i++) {
                    float offset=float(i);
                    if(abs(offset)>ceil(3.0*sigma)) continue;
                    float x=offset/sigma;
                    float weight=exp(-0.5*x*x);
                    color+=texture2D(image,point+texelStep*offset)*weight;
                    total+=weight;
                }
                gl_FragColor=color/total;
            }
            """;
    static final String DOWN = """
            #version 120
            uniform sampler2D image;
            uniform vec2 texel;
            varying vec2 point;
            void main() {
                vec2 d=texel*0.5;
                gl_FragColor=(texture2D(image,point)*4.0+texture2D(image,point-d)
                +texture2D(image,point+d)+texture2D(image,point+vec2(d.x,-d.y))
                +texture2D(image,point+vec2(-d.x,d.y)))/8.0;
            }
            """;
    static final String UP = """
            #version 120
            uniform sampler2D image;
            uniform vec2 texel;
            varying vec2 point;
            void main() {
                vec2 d=texel*0.5;
                gl_FragColor=(texture2D(image,point+vec2(-2.0*d.x,0.0))
                +texture2D(image,point+vec2(-d.x,d.y))*2.0
                +texture2D(image,point+vec2(0.0,2.0*d.y))
                +texture2D(image,point+d)*2.0
                +texture2D(image,point+vec2(2.0*d.x,0.0))
                +texture2D(image,point+vec2(d.x,-d.y))*2.0
                +texture2D(image,point+vec2(0.0,-2.0*d.y))
                +texture2D(image,point-d)*2.0)/12.0;
            }
            """;
    static final String COMPOSITE = """
            #version 120
            uniform sampler2D image;
            uniform sampler2D original;
            uniform float amount;
            uniform vec2 viewport;
            varying vec2 point;
            void main() { gl_FragColor = mix(texture2D(original,gl_FragCoord.xy/viewport),texture2D(image,point),amount); }
            """;
    static final String BACKDROP = """
            #version 120
            uniform sampler2D image;
            uniform sampler2D original;
            uniform vec2 viewport;
            uniform float amount;
            varying vec2 point;
            varying vec4 shape;
            void main() {
                vec2 q=abs(point)-shape.xy+shape.z;
                float d=cornerDistance(q,shape.xy,shape.z)+min(max(q.x,q.y),0.0);
                float aa=max(fwidth(d),0.0001);
                vec2 uv=gl_FragCoord.xy/viewport;
                gl_FragColor=mix(texture2D(original,uv),texture2D(image,uv),amount)
                    *(1.0-smoothstep(-aa*0.5,aa*0.5,d))*clipCoverage();
            }
            """;

    /** Backdrop blur confined to an arbitrary coverage mask instead of a rounded rectangle. */
    static final String MASKED_BACKDROP = """
            #version 120
            uniform sampler2D image;
            uniform sampler2D original;
            uniform sampler2D mask;
            uniform vec2 viewport;
            uniform float amount;
            varying vec2 point;
            varying vec4 tint;
            void main() {
                vec2 uv=gl_FragCoord.xy/viewport;
                float coverage=texture2D(mask,point).a;
                gl_FragColor=mix(texture2D(original,uv),texture2D(image,uv),amount)
                    *tint*coverage*clipCoverage();
            }
            """;

    final int id;
    final int clipCount, clipBoxes, clipRadii, clipTransform, cornerSmoothing;
    long clipRevision = Long.MIN_VALUE;
    UiShader(String fragment) { this(VERTEX, fragment); }
    UiShader(String vertexSource, String fragment) {
        int vertex = compile(GL20.GL_VERTEX_SHADER, vertexSource), pixel = 0, program = 0;
        try {
            if (fragment.contains("clipCoverage()")) fragment = fragment.replace("#version 120", "#version 120\n" + CORNERS + CLIP);
            else if (fragment.contains("cornerDistance(")) fragment = fragment.replace("#version 120", "#version 120\n" + CORNERS);
            pixel = compile(GL20.GL_FRAGMENT_SHADER, fragment);
            program = GL20.glCreateProgram();
            GL20.glAttachShader(program, vertex); GL20.glAttachShader(program, pixel);
            GL20.glLinkProgram(program);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0)
                throw new IllegalStateException("UI shader link: " + GL20.glGetProgramInfoLog(program, 4096));
            id = program;
            clipCount = uniform("clipCount"); clipBoxes = uniform("clipBoxes[0]");
            clipRadii = uniform("clipRadii[0]"); clipTransform = uniform("clipTransform");
            cornerSmoothing = uniform("cornerSmoothing");
        } catch (RuntimeException failure) {
            if (program != 0) GL20.glDeleteProgram(program);
            throw failure;
        } finally { GL20.glDeleteShader(vertex); if (pixel != 0) GL20.glDeleteShader(pixel); }
    }
    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source); GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(shader, 4096); GL20.glDeleteShader(shader);
            throw new IllegalStateException("UI shader compile: " + log);
        }
        return shader;
    }
    int uniform(String name) { return GL20.glGetUniformLocation(id, name); }
    @Override public void close() { GL20.glDeleteProgram(id); }
}
