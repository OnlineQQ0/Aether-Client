#version 330

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

layout(std140) uniform MenuFigure {
    mat4 View;
    // direction of the main light, seen from the island, and its colour
    vec4 Sun;
    vec4 SunColor;
    // light from everywhere, light from the viewer
    vec4 Around;
    vec4 Front;
    // xy: where on the picture the middle of the island is
    vec4 Place;
    // head, body, arms, legs, and the last one for what doesn't move
    mat4 Bones[8];
};

out vec2 texCoord;
out vec3 normal;
out float faint;

void main() {
    // the number of the bone travels in the red of the colour
    mat4 bone = Bones[int(Color.r * 255.0 + 0.5)];
    gl_Position = View * (bone * vec4(Position, 1.0));
    gl_Position.xy += Place.xy * gl_Position.w;
    texCoord = UV0;
    faint = Color.g;
    normal = mat3(bone) * Normal;
}
