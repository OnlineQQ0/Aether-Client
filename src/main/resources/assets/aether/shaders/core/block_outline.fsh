#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 vertexColor;
noperspective in vec2 place;
flat in vec2 lineSize;

out vec4 fragColor;

void main() {
    vec4 color = vertexColor * ColorModulator;
    if (lineSize.y > 0.0) {
        float past = max(max(-place.x, place.x - lineSize.x), 0.0);
        color.a *= clamp(lineSize.y * 0.5 + 0.5 - length(vec2(past, place.y)), 0.0, 1.0);
    }
    if (color.a <= 0.0) discard;
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
