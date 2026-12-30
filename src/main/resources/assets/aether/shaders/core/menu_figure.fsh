#version 330

uniform sampler2D Sampler0;

in vec2 texCoord;
in vec3 normal;
in float faint;

layout(std140) uniform MenuFigure {
    mat4 View;
    vec4 Sun;
    vec4 SunColor;
    vec4 Around;
    vec4 Front;
    vec4 Place;
    vec4 Bends;
    mat4 Bones[8];
};

out vec4 fragColor;

void main() {
#ifdef SHADE
    fragColor = vec4(0.0, 0.0, 0.0, texture(Sampler0, texCoord).a * 0.5);
#else
    // the borders between the pixels of a texture are one pixel of the screen wide: sharp ones would crawl when the island sways
    vec2 size = vec2(textureSize(Sampler0, 0)), at = texCoord * size;
    vec2 wide = max(fwidth(at), 1e-4), border = floor(at + 0.5), spot = border + clamp((at - border) / wide, -0.5, 0.5);
#ifdef TILES
    // never the neighbour in the atlas
    float tile = floor(at.x / 16.0) * 16.0;
    spot = vec2(clamp(spot.x, tile + 0.5, tile + 15.5), clamp(spot.y, 0.5, 15.5));
#endif
    vec4 color = texture(Sampler0, spot / size);
#ifdef GRASS
    if (color.a < 0.004) discard;
    vec3 n = vec3(0.0, 1.0, 0.0);
#else
    if (color.a < 0.5) discard;
    vec3 n = normalize(normal);
#endif
    vec3 base = pow(color.rgb, vec3(2.2));
    vec3 lit = base * (Around.rgb * (0.68 + 0.32 * n.y) + SunColor.rgb * max(dot(n, Sun.xyz), 0.0) + Front.rgb * max(dot(n, normalize(vec3(0.25, 0.1, 1.0))), 0.0));
#if defined(TILES) && !defined(GRASS)
    // the glass of the lamp
    if (color.a < 0.95) lit = base * 1.6;
#endif
    lit = lit * (2.51 * lit + 0.03) / (lit * (2.43 * lit + 0.59) + 0.14);
    fragColor = vec4(pow(clamp(lit, 0.0, 1.0), vec3(0.4545)), 1.0);
#ifdef GRASS
    fragColor *= color.a * (1.0 - faint);
#endif
#endif
}
