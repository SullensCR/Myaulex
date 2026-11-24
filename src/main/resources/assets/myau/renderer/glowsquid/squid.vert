#version 120

varying vec2 tex;

uniform float time;
uniform vec2 viewport;
uniform float seed;
uniform int instanceId;

float rand(float v){
    return fract(sin(v * 12.9898 + seed) * 43758.5453);
}

void main() {
    float fid = float(instanceId);
    float scale = max(0.5, 2.5 * rand(17.0 * fid + 3.0 + 7.0));

    float time_per_run = max(2.0 / scale, 1.0) * (5.0 + 30.0 * rand(7.0 * fid + 2.0));
    float time_offset = 3.0 + 5.0 * rand(23.0 * fid + 1.0);
    float run = (time + time_offset) / time_per_run;

    float run_int = floor(run);
    // smaller ones have more cycles (so they don't zoom)
    float cycles_per_run = max(2.0 / scale, 1.0) * (5.0 + 6.0 * rand(3.0 * fid + 11.0 + 3.0 * run_int));
    float delta_y = viewport.y * (2.0 * rand(13.0 * fid + 5.0 * run_int) - 1.0);
    float variant = floor(min(run_int / 30.0, 1.0) * 1.02 * rand(7.0 * fid + 2.0 * run_int));

    float run_time = fract(run);

    float cycle = run_time * cycles_per_run;

    float cycle_phase = fract(cycle);
    float frame = floor(cycle_phase * 10.0); // sprite count

    float progress = (floor(cycle) + pow(fract(cycle_phase), 8.0)) / cycles_per_run;
    float sprite_size = 2.0 * scale * 32.0;
    float x = (1.0 - progress) * (viewport.x + sprite_size) - sprite_size;
    float y = (1.0 - progress) * viewport.y + delta_y;

    // hack - scale = distance, for fake perspective
    gl_Position = vec4(2.0 * vec2(gl_Vertex.x * scale + x, gl_Vertex.y * scale + y) / viewport - 1.0, -scale / 4.0, 1.0);
    tex = vec2((gl_MultiTexCoord0.x + variant) / 2.0, (1.0 - gl_MultiTexCoord0.y + frame) / 10.0);
}
