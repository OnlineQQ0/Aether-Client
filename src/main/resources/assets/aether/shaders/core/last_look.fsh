#version 330

#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    // a finished frame has any alpha at all: only the colour of the quad says how much of it shows
    fragColor = vec4(texture(Sampler0, texCoord0).rgb, vertexColor.a) * ColorModulator;
}
