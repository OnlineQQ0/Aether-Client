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
    // how far elbows and knees are bent: right arm, left arm, right leg, left leg
    vec4 Bends;
    // head, body, arms, legs, and the last one for what doesn't move
    mat4 Bones[8];
};

out vec2 texCoord;
out vec3 normal;
out float faint;

// the texture is squeezed or stretched only this far above and below a joint
const float SOFT = 3.0;

// A limb bends in its middle. Both halves are cut along the plane between them, so there is neither a gap outside nor an overlap inside.
void bend(int limb, bool lower, inout vec3 at, inout vec3 toward) {
    float turn = Bends[limb], joint = limb < 2 ? 18.0 : 6.0, along = at.y - joint, cut = -at.z * tan(turn * 0.5);
    if (!lower) {
        at.y += cut * (1.0 - clamp(along / SOFT, 0.0, 1.0));
        return;
    }
    along -= cut * clamp(along / SOFT + 1.0, 0.0, 1.0);
    float c = cos(turn), s = sin(turn);
    at = vec3(at.x, joint + along * c - at.z * s, along * s + at.z * c);
    toward = vec3(toward.x, toward.y * c - toward.z * s, toward.y * s + toward.z * c);
}

void main() {
    // the number of the bone travels in the red of the colour
    int number = int(Color.r * 255.0 + 0.5);
    mat4 bone = Bones[number];
    vec3 at = Position, toward = Normal;
    if (number > 1 && number < 6) bend(number - 2, Color.b > 0.0, at, toward);
    gl_Position = View * (bone * vec4(at, 1.0));
    gl_Position.xy += Place.xy * gl_Position.w;
    texCoord = UV0;
    faint = Color.g;
    normal = mat3(bone) * toward;
}
