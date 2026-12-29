#version 330

uniform sampler2D InSampler;

in vec2 texCoord;

layout(std140) uniform ColorGradeConfig {
    // rgb: added to the shadows; a: contrast
    vec4 Shadows;
    // rgb: added to the lights; a: how much more saturation weak colours get
    vec4 Lights;
    // rgb: white point; a: saturation of everything
    vec4 White;
    float Strength;
    // how much lighter the shade gets, as if light came from everywhere
    float Lift;
};

out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

float noise(vec2 pixel) {
    return fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
}

vec3 grade(vec3 color) {
    // skin, wood and red things: a cooler white or teal shadows would turn them grey, more saturation orange
    float red = clamp((color.r - max(color.g, color.b)) / (color.r + 0.1) * 2.5, 0.0, 1.0);
    color *= mix(White.rgb, vec3(1.0), red);

    float luma = dot(color, LUMA);
    // what is nearly black stays, or the night would turn grey
    float light = 1.0 + Lift * max(1.0 - luma, 0.0) * smoothstep(0.0, 0.3, luma);
    color *= light;
    luma *= light;
    float weak = 1.0 - (max(color.r, max(color.g, color.b)) - min(color.r, min(color.g, color.b)));
    color = luma + (color - luma) * (White.a + Lights.a * weak * weak * (1.0 - 0.5 * red));

    color += Shadows.rgb * (1.0 - luma) * (1.0 - luma) * (1.0 - 0.7 * red) + Lights.rgb * luma * luma;
    // steeper in the middle, unchanged at black and white
    return color + Shadows.a * (color - 0.5) * color * (1.0 - color) * 4.0;
}

void main() {
    vec3 color = texture(InSampler, texCoord).rgb;
    color = mix(color, clamp(grade(color), 0.0, 1.0), Strength);
    // the screen has 256 steps of a colour: without the grain a night sky pulled apart would show them as bands
    fragColor = vec4(color + (noise(gl_FragCoord.xy) - 0.5) / 255.0, 1.0);
}
