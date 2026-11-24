#version 120
uniform sampler2D squid;

varying vec2 tex;

void main() {
    vec4 tex = texture2D(squid, tex);
    if (tex.a == 0.0) {
        discard;
    }
    gl_FragColor = tex;
}
