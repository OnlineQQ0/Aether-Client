#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
// a line: its thickness in pixels, signed by the side of the line this corner is on, and its length; a face: zeros
in vec2 UV0;
// from this end of the line to the other
in vec3 Normal;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
// in pixels: along the line from this end's side, and across it
noperspective out vec2 place;
flat out vec2 lineSize;

// a little nearer to the camera than the block's own faces, as the game does with its lines
const float VIEW_SHRINK = 1.0 - (1.0 / 256.0);
const float NEAR = 0.05;

vec4 project(vec3 position) {
    return ProjMat * vec4((ModelViewMat * vec4(position, 1.0)).xyz * VIEW_SHRINK, 1.0);
}

void main() {
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color;
    place = vec2(0.0);
    lineSize = vec2(0.0);

    vec4 here = project(Position);
    if (UV0.x == 0.0) {
        gl_Position = here;
        return;
    }
    vec4 there = project(Position + Normal * UV0.y);
    // an end behind the camera has no place on the screen: the line is cut where it passes the camera
    if (here.w < NEAR && there.w > NEAR) here = mix(here, there, (NEAR - here.w) / (there.w - here.w));
    else if (there.w < NEAR && here.w > NEAR) there = mix(there, here, (NEAR - there.w) / (here.w - there.w));

    vec2 pixels = ScreenSize * 0.5;
    vec2 along = (there.xy / there.w - here.xy / here.w) * pixels;
    float span = length(along);
    vec2 direction = span > 0.001 ? along / span : vec2(1.0, 0.0);
    // room for the round end and for the soft edge
    float reach = abs(UV0.x) * 0.5 + 1.0;
    // the two ends look at each other, so their left sides are opposite
    vec2 offset = vec2(-direction.y, direction.x) * sign(UV0.x) * reach - direction * reach;
    gl_Position = vec4(here.xy + offset / pixels * here.w, here.zw);
    bool first = dot(Normal, vec3(1.0)) > 0.0;
    place = vec2(first ? -reach : span + reach, reach * sign(UV0.x) * (first ? 1.0 : -1.0));
    lineSize = vec2(span, abs(UV0.x));
}
