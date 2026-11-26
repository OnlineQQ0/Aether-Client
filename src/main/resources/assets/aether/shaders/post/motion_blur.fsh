#version 330

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform MotionBlurConfig {
    // current clip space to the previous frame's clip space
    mat4 Reproject;
    float Exposure;
};

out vec4 fragColor;

const int SAMPLES = 16;
// longest smear, as a share of the screen height: keeps a sudden flick from turning the picture into streaks
const float MAX_LENGTH = 0.08;

// a different offset per pixel turns the gaps between samples into fine grain instead of visible copies
float noise(vec2 pixel) {
    return fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec4 here = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    vec4 before = Reproject * vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    if (Exposure <= 0.0 || before.w <= 0.0) {
        fragColor = vec4(here.rgb, 1.0);
        return;
    }
    vec2 velocity = (texCoord - (before.xy / before.w * 0.5 + 0.5)) * Exposure;
    float span = length(velocity * vec2(OutSize.x / OutSize.y, 1.0));
    if (span > MAX_LENGTH) velocity *= MAX_LENGTH / span;
    if (span * OutSize.y < 0.5) {
        fragColor = vec4(here.rgb, 1.0);
        return;
    }

    float jitter = noise(gl_FragCoord.xy);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < SAMPLES; i++) {
        float t = (float(i) + jitter) / float(SAMPLES) - 0.5;
        sum += texture(InSampler, clamp(texCoord + velocity * t, 0.0, 1.0)).rgb;
    }
    fragColor = vec4(sum / float(SAMPLES), 1.0);
}
