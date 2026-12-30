#version 330

// The living backdrops of the main menu, made of nothing but numbers: SCENE 0 is a lake under the northern lights,
// 1 a flight above the clouds, 2 a valley of blocks that goes through its day. SCENE 3 works out the large shapes of the
// mountains at the lake, once, into a texture. The camera stands still, so what was drawn stays valid: every frame adds a
// little to the picture that is already there, which smooths edges and grain away.

uniform sampler2D Noise;
uniform sampler2D Land;
uniform sampler2D Peaks;

layout(std140) uniform MenuScene {
    vec2 Size;
    // where inside a pixel this frame looks
    vec2 Jitter;
    float Time;
    // how much of this frame goes into the picture
    float Share;
    int Detail;
};

out vec4 fragColor;

float fine = 1.;

// pow() of a negative number has no value on some video cards
float sq(float x) {
    return x * x;
}

float hs(vec2 p) {
    uvec2 q = uvec2(ivec2(floor(p)) + 32768) * uvec2(1597334673u, 3812015801u);
    return float((q.x ^ q.y) * 1597334673u) / 4294967295.;
}
float n2(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * f * (f * (f * 6. - 15.) + 10.);
    return mix(mix(hs(i), hs(i + vec2(1, 0)), f.x), mix(hs(i + vec2(0, 1)), hs(i + 1.), f.x), f.y);
}
float n3(vec3 x) {
    vec3 p = floor(x), f = fract(x);
    f = f * f * (3. - 2. * f);
    vec2 rg = textureLod(Noise, (p.xy + vec2(37, 239) * p.z + f.xy + .5) / 256., 0.).yx;
    return mix(rg.x, rg.y, f.z);
}
float nt(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    return textureLod(Noise, (i + f * f * (3. - 2. * f) + .5) / 256., 0.).y;
}
float fbm(vec2 p, int oct) {
    float a = .5, s = 0.;
    for (int i = 0; i < oct; i++) { s += a * n2(p); a *= .5; p = mat2(1.6, 1.2, -1.2, 1.6) * p; }
    return s;
}
float stars(vec3 rd, float dens) {
    vec2 p = rd.xy / max(rd.z, .15) * 90., c = floor(p);
    float h = hs(c + 7.);
    if (h > dens) return 0.;
    vec2 at = c + .25 + .5 * vec2(hs(c + 31.), hs(c + 57.));
    float size = .11 + .15 * pow(hs(c + 91.), 5.);
    return smoothstep(size, 0., length(p - at)) * (.35 + .65 * hs(c + 13.)) * (.75 + .25 * sin(Time * (1. + 3. * hs(c + 3.)) + h * 900.));
}
float meteor(vec2 uv, float every) {
    float n = floor(Time / every), t = fract(Time / every) * every;
    if (t > 1.1) return 0.;
    vec2 a = vec2(mix(-1., .7, hs(vec2(n, 4))), mix(.25, .47, hs(vec2(n, 9)))), dir = normalize(vec2(1., -.38)) * (hs(vec2(n, 2)) > .5 ? vec2(1) : vec2(-1, 1));
    vec2 head = a + dir * t * .95, q = uv - head;
    float along = -dot(q, dir), across = abs(q.x * dir.y - q.y * dir.x);
    return smoothstep(.0022, 0., across) * step(0., along) * exp(-along * 11.) * smoothstep(1.1, .3, t);
}
float bird(vec2 p, float s, float ph) {
    p /= s;
    p.x = abs(p.x);
    float up = .45 * sin(ph) + .15;
    vec2 b = vec2(1., up), q = p - b * clamp(dot(p, b) / dot(b, b), 0., 1.) + vec2(0, .22 * sin(clamp(p.x, 0., 1.) * 3.14));
    return smoothstep(.13, .05, length(q));
}
float flock(vec2 uv, float y, float speed) {
    float s = 0.;
    for (int i = 0; i < 7; i++) {
        float k = float(i), side = mod(k, 2.) * 2. - 1., rank = ceil(k / 2.);
        float x = mod(Time * speed, 3.6) - 1.8;
        vec2 at = vec2(x - rank * .045 + .01 * sin(Time * .7 + k * 2.), y + side * rank * .016 + .012 * sin(Time * .5 + k) + .05 * sin(Time * .11));
        s = max(s, bird(uv - at, .0125 + .002 * hs(vec2(k, 1)), Time * 5.5 + k * 1.7));
    }
    return s;
}

#if SCENE == 0 || SCENE == 3
// ---- a lake under the northern lights
const vec3 MOON = normalize(vec3(-.55, .5, .55));
// a curtain is thinner than the way from one layer to the next: its light is taken over that whole way, not at a random place in it
float curtain(float at, float thin, float way) {
    vec2 e = at + vec2(.5, -.5) * way, f = sign(e) * (1. - exp(-abs(e) * thin));
    return (f.x - f.y) / (thin * way);
}
vec3 aurora(vec3 rd, int layers) {
    vec3 sum = vec3(0);
    if (rd.y < .01) return sum;
    float far = 1. / (rd.y * 1.9 + .32), way = max(abs(rd.z) * far * .012 * 34. / float(layers), 1e-3);
    for (int i = 0; i < layers; i++) {
        float k = (float(i) + .5) * 34. / float(layers);
        vec2 q = rd.xz * ((.82 + k * .012) * far);
        q += .24 * vec2(nt(q * 1.2 + Time * .035), nt(q * 1.5 - Time * .03) - .5);
        float rays = .35 + .65 * nt(vec2(q.x * 13. + Time * .12, Time * .22)) * (.6 + .8 * nt(vec2(q.x * 3. - Time * .07, 5.)));
        float one = q.y - .70 - .16 * sin(q.x * 1.5 + Time * .06), two = q.y - 1.12 - .2 * sin(q.x * 1.05 - Time * .045 + 2.);
        float c = (curtain(one, 46., way) + .6 * curtain(two, 30., way)) * rays;
        vec3 tint = mix(vec3(.10, .72, .50), vec3(.36, .26, .74), smoothstep(2., 25., k));
        sum += tint * c * exp(-k * .062);
    }
    return sum * .27 * 34. / float(layers) * smoothstep(.01, .16, rd.y);
}
vec3 night(vec3 rd, float dith, bool full) {
    float y = max(rd.y, 0.);
    vec3 c = mix(vec3(.052, .078, .135), vec3(.008, .012, .032), pow(clamp(y * 1.7, 0., 1.), .6));
    float d = dot(rd, MOON);
    c += vec3(.55, .62, .8) * (.05 * pow(max(d, 0.), 24.) + .10 * pow(max(d, 0.), 220.));
    if (full) {
        float r = acos(clamp(d, -1., 1.)) / .026;
        if (r < 1.) {
            float mare = n2(rd.xy * 150.) * .5 + n2(rd.xy * 330.) * .3;
            c = vec3(.95, .94, .9) * (.62 + .5 * (1. - mare)) * smoothstep(1., .93, r) * (1. - .25 * r * r);
        } else c += vec3(.8, .87, 1.) * stars(rd, .2) * smoothstep(0., .14, rd.y);
    }
    return c + aurora(rd, Detail == 0 ? 10 : full ? 26 : 12);
}
// the large shapes of the mountains never change, so they are worked out once: height, what the small shapes may add, their weight
const vec2 LAND = vec2(150., 100.);
const ivec2 BAKED = ivec2(2048, 1024);
vec4 bake(vec2 p) {
    // the shore bends around the water, with a cape here and there
    float x = p.x + 2.5, beyond = p.y - (34. - .030 * x * x + 5. * (n2(p * .13 + 3.) - .5) + 1.6 * (n2(p * .5) - .5));
    float a = .5, s = 0., w = 1.;
    vec2 q = p * .062 + vec2(3.7, 8.2);
    for (int i = 0; i < 5; i++) {
        float n = 1. - abs(2. * n2(q) - 1.);
        n *= n;
        s += a * n * w;
        w = clamp(n * 1.7, 0., 1.);
        a *= .48;
        q = mat2(1.6, 1.2, -1.2, 1.6) * q;
    }
    float k = smoothstep(1., 26., beyond) * 18. * (1. - .55 * exp(-sq((p.x + 7.) / 15.)));
    return vec4(k * s + clamp(beyond * .07, -.3, .8), k * a, w, 1);
}
// eight bits are too few for a height, so it takes two of the four numbers, and the way between two pixels is done by hand
vec4 intoEight(vec4 v) {
    float high = clamp((v.x + 1.) / 24., 0., 1.) * 255., whole = floor(high);
    return vec4(whole / 255., high - whole, v.y * 4., v.z);
}
vec4 peak(ivec2 p) {
    vec4 t = texelFetch(Peaks, clamp(p, ivec2(0), BAKED - 1), 0);
    return vec4((t.x + t.y / 255.) * 24. - 1., t.z * .25, t.w, 0);
}
vec4 large(vec2 p) {
    vec2 q = vec2(p.x / LAND.x + .5, p.y / LAND.y) * vec2(BAKED) - .5, f = fract(q);
    ivec2 i = ivec2(floor(q));
    return mix(mix(peak(i), peak(i + ivec2(1, 0)), f.x), mix(peak(i + ivec2(0, 1)), peak(i + 1), f.x), f.y);
}
float small(vec2 p, vec4 l) {
    float a = l.y, s = l.x, w = l.z;
    vec2 q = p * .062 + vec2(3.7, 8.2);
    const mat2 m = mat2(1.6, 1.2, -1.2, 1.6);
    q = m * (m * (m * (m * (m * q))));
    for (int i = 0; i < 4; i++) {
        float n = 1. - abs(2. * n2(q) - 1.);
        n *= n;
        s += a * n * w;
        w = clamp(n * 1.7, 0., 1.);
        a *= .48;
        q = m * q;
    }
    return s;
}
// how closely a ray that missed the mountains went by, and where: their edge in the water is softened by it
float passed, passedAt;
bool climb(vec3 ro, vec3 rd, float most, int steps, bool close, out float t) {
    t = max(1., (13. - ro.z) / max(rd.z, .3));
    float was = t, least = close && Detail > 0 ? .0045 : .013;
    close = close && Detail > 0;
    passed = 1.; passedAt = 0.;
    for (int i = 0; i < steps; i++) {
        vec3 p = ro + rd * t;
        vec4 l = large(p.xz);
        float d = p.y - l.x;
        if (close) {
            float more = l.y * (l.z + .93);
            d = d > more ? d - .5 * more : p.y - small(p.xz, l);
        }
        if (d < 0.) {
            // the exact place, or the steps show as stripes
            for (int k = 0; k < 7; k++) {
                float mid = .5 * (was + t);
                vec3 m = ro + rd * mid;
                vec4 n = large(m.xz);
                if (m.y < (close ? small(m.xz, n) : n.x)) t = mid; else was = mid;
            }
            return true;
        }
        if (d < passed * t) { passed = d / t; passedAt = t; }
        was = t;
        if (t > most || p.y > 24.) { t = 1e4; return false; }
        t += max(d * (close ? .27 : Detail > 0 ? .36 : .55), least * t);
    }
    t = 1e4;
    return false;
}
float height(vec2 p, bool close) { vec4 l = large(p); return close && Detail > 0 ? small(p, l) : l.x; }
const vec3 HAZE = vec3(.050, .080, .125);
vec3 rock(vec3 p, vec3 rd, float t, bool close) {
    float e = max(.0036 * t, close && Detail > 0 ? 0. : .09), h = height(p.xz, close);
    vec3 n = normalize(vec3(h - height(p.xz + vec2(e, 0), close), e, h - height(p.xz + vec2(0, e), close)));
    float rough = close ? n2(p.xz * 3.) - .5 : 0., line = 3.0 + 2.6 * n2(p.xz * .22) + rough;
    float snow = smoothstep(line - (close ? .4 : 1.2), line + (close ? 2. : 3.), p.y) * smoothstep(.30, .50, n.y + .25 * rough);
    float wood = (1. - smoothstep(line - 2.4, line - .6, p.y)) * smoothstep(.34, .52, n.y);
    vec3 base = mix(vec3(.052, .056, .070), vec3(.52, .60, .74), snow);
    base = mix(base, vec3(.017, .034, .033) * (.55 + .9 * n2(p.xz * vec2(9., 5.))), wood);
    vec3 c = base * (vec3(.62, .70, .92) * max(dot(n, MOON), 0.) * 1.15 + vec3(.055, .082, .115) + vec3(.05, .20, .15) * (.35 + .65 * max(dot(n, normalize(vec3(.1, .8, -.5))), 0.)) * .55);
    c = mix(c, HAZE, 1. - exp(-sq(t * .0105)));
    return mix(c, HAZE * 1.75 + vec3(0, .012, .012), .80 * exp(-max(p.y - .6, 0.) * .62) * smoothstep(20., 38., t));
}
// ---- spruces along the shore and a house among them, on upright planes one behind the other
const vec2 HOME = vec2(-3.1, 30.6);
float spruce(vec2 q, float tall, float px) {
    float v = q.y / tall;
    if (v < 0. || v > 1.) return 0.;
    float wide = tall * (.21 * (1. - v) * (.62 + .38 * (1. - fract(v * 8. + .3 * sign(q.x)))) + .012);
    return smoothstep(px, -px, abs(q.x) - wide);
}
float box(vec2 p, vec2 b, float px) { vec2 d = abs(p) - b; return smoothstep(px, -px, max(d.x, d.y)); }
vec4 house(vec2 q, float px) {
    float roofLine = .98 - abs(q.x) * .72;
    float wall = box(q - vec2(0, .3), vec2(.62, .32), px), gable = smoothstep(px, -px, abs(q.x) - .62) * step(.3, q.y) * smoothstep(-px, px, roofLine - q.y);
    float roof = smoothstep(px, -px, abs(q.x) - .84) * smoothstep(-px, px, roofLine + .07 - q.y) * smoothstep(-px, px, q.y - roofLine + .03);
    float pipe = box(q - vec2(.36, .92), vec2(.07, .2), px), body = max(max(wall, gable), max(roof, pipe));
    vec3 c = vec3(.030, .023, .022) * (.75 + .5 * step(.5, fract(q.y * 9.)));
    c = mix(c, vec3(.17, .21, .28), roof);
    float light = 0.;
    for (int i = -1; i < 2; i += 2) { vec2 w = q - vec2(.31 * float(i), .33); light = max(light, box(w, vec2(.13, .12), px) * (1. - .8 * max(box(w, vec2(.012, .12), px), box(w, vec2(.13, .012), px)))); }
    light = max(light, box(q - vec2(0, .68), vec2(.07, .07), px));
    return vec4(c + vec3(2.3, 1.18, .42) * light * (1. - roof) * (.93 + .05 * sin(Time * 3.1) + .04 * sin(Time * 7.7)), body);
}
// colour in front of the land, already multiplied by how much it covers
vec4 shore(vec3 ro, vec3 rd, float far, bool close, float before, float blur) {
    vec4 sum = vec4(0);
    if (rd.z < .05) return sum;
    int rows = close && Detail > 0 ? 30 : 15;
    float gap = 30. * .74 / float(rows);
    for (int i = 0; i < rows; i++) {
        float z = 15. + float(i) * gap, t = (z - ro.z) / rd.z;
        if (t > far + .6 || sum.a > .97) break;
        vec2 p = ro.xy + rd.xy * t;
        if (p.y > 3.4 || p.y < -.05) continue;
        float px = max(.6 * (t + before) / (1.32 * Size.y), .004) + blur * t, air = 1. - exp(-sq(t * .0125));
        if (z > HOME.y && z - gap <= HOME.y) {
            float y0 = max(large(HOME).x, .02);
            vec2 q = p - vec2(HOME.x, y0);
            vec4 h = house(q, px);
            sum += vec4(mix(h.rgb, HAZE, air * .6) * h.a, h.a) * (1. - sum.a);
            // warm air around the windows, smoke over the chimney
            sum.rgb += vec3(.60, .28, .09) * .22 * exp(-dot(q - vec2(0, .3), q - vec2(0, .3)) * 1.1) * (1. - sum.a);
            vec2 s = q - vec2(.36 + .22 * q.y * q.y * .35 + .10 * sin(q.y * 2.2 - Time * .5) * q.y * .5, 1.1);
            float smoke = step(0., s.y) * exp(-sq(s.x / (.05 + .13 * s.y))) * exp(-s.y * 1.1) * (.4 + .6 * nt(vec2(q.x * 3., q.y * 2.4 - Time * .6))) * .42;
            sum += vec4(vec3(.16, .19, .25) * smoke, smoke) * (1. - sum.a);
        }
        float cell = .62, id = floor(p.x / cell);
        for (int k = -1; k < 2; k++) {
            float c = id + float(k), a = hs(vec2(c, float(i) * 13. + 5.));
            float x = (c + .5 + .7 * (hs(vec2(c, float(i) * 7. + 1.)) - .5)) * cell, h = large(vec2(x, z)).x;
            if (h < .035 || h > 2.4 || a < .22) continue;
            if (abs(x - HOME.x) < 1.15 && z < HOME.y + 1.) continue;
            float tall = .75 + 1.25 * a * a + .35 * hs(vec2(c, 77.)), foot = close ? h - .03 : 0., cover = spruce(p - vec2(x + .012 * sin(Time * .9 + c) * (p.y - h), foot), tall + h - foot, px);
            if (cover <= 0.) continue;
            vec3 leaf = vec3(.0085, .0185, .021) * (.7 + .8 * hs(vec2(c, float(i)))) + vec3(.030, .050, .060) * smoothstep(0., .5, (x - p.x) / tall * 3.) * (p.y - h) / tall;
            leaf = mix(leaf, HAZE, air + .30 * exp(-max(p.y, 0.) * 2.2) * smoothstep(12., 30., t));
            sum += vec4(leaf, 1) * cover * (1. - sum.a);
        }
    }
    return sum;
}
vec3 lake(vec2 uv, float dith) {
    vec3 ro = vec3(0, 1.25, 0), rd = normalize(vec3(uv.x, uv.y + .085, 1.32));
    float t, tw = rd.y < 0. ? -ro.y / rd.y : 1e4;
    bool land = climb(ro, rd, min(tw + .5, 96.), Detail > 0 ? 260 : 100, true, t);
    vec3 c;
    if (land && t < tw) c = rock(ro + rd * t, rd, t, true);
    else if (rd.y >= 0. || tw > 90.) { c = night(rd, dith, true); c += vec3(.85, .9, 1.) * meteor(uv, 9.); t = 1e4; }
    else {
        vec3 p = ro + rd * tw;
        float gust = smoothstep(.42, .75, n2(p.xz * vec2(.07, .16) + vec2(Time * .05, Time * .02))), amp = (.0045 + .020 * gust) / (1. + tw * .03);
        vec2 q = p.xz * vec2(1.3, 3.4);
        // ripples smaller than a pixel can't be drawn one by one: they fade out and blur what the water shows
        float pixel = tw * tw / (ro.y * 1.32 * Size.y), large = smoothstep(.65, .15, pixel * 5.4), fine = smoothstep(.65, .15, pixel * 13.);
        vec2 wave = vec2((n2(q * 1.7 + Time * .5) - .5) * large + .6 * (n2(q * 4.1 - Time * .7) - .5) * fine, 2.2 * ((n2(q * 1.5 + 40. - Time * .55) - .5) * large + .6 * (n2(q * 3.7 + Time * .8) - .5) * fine)) * amp;
        float blur = .0012 + amp * (.16 * (1. - fine) + .22 * (1. - large));
        // a fish now and then
        for (int i = 0; i < 2; i++) {
            float every = 7. + 4. * float(i), n = floor(Time / every), age = Time - n * every;
            vec2 d = p.xz - vec2(mix(-5., 2.5, hs(vec2(n, 21 + i))), mix(6., 15., hs(vec2(n, 31 + i))));
            float r = length(d) + 1e-4, front = age * .75;
            wave += d / r * .055 * sin((r - front) * 15.) * exp(-sq((r - front) * 2.6)) * exp(-age * .75);
        }
        vec3 n = normalize(vec3(wave.x, 1., wave.y)), r = reflect(rd, n);
        r.y = abs(r.y) + .002;
        float far;
        vec3 s;
        if (climb(p, r, 96., Detail > 0 ? 90 : 60, false, far)) s = rock(p + r * far, r, far + tw, false);
        else {
            s = night(r, dith, false);
            float edge = smoothstep(max(blur * 2.5, .008), 0., passed);
            if (edge > 0.) s = mix(s, rock(p + r * passedAt, r, passedAt + tw, false), edge);
        }
        if (far > 95.) far = 1e4;
        vec4 w = shore(p, r, far, false, tw, blur);
        s = s * (1. - w.a) + w.rgb;
        float f = .05 + .95 * pow(1. - max(dot(-rd, n), 0.), 3.2);
        c = mix(vec3(.005, .014, .024), s, clamp(f, 0., .90));
        c += vec3(.75, .82, 1.) * pow(max(dot(r, MOON), 0.), 380.) * .8;
        // fog that creeps over the water
        float mist = smoothstep(.45, .85, fbm(p.xz * vec2(.10, .3) + vec2(Time * .035, 0), 4)) * smoothstep(9., 26., tw);
        c = mix(c, vec3(.075, .110, .155), mist * .5);
        t = tw;
    }
    vec4 w = shore(ro, rd, t, true, 0., 0.);
    return (c * (1. - w.a) + w.rgb) * 1.12;
}

#endif
#if SCENE == 1
// ---- above the clouds
const vec3 SUN = normalize(vec3(-.42, .075, 1.));
float puff(vec3 p, int oct) {
    vec3 q = p * .42 + vec3(Time * .022, 0, Time * .034);
    float big = n3(p * vec3(.085, .0, .085) + vec3(4., 0, Time * .006)) * 1.9 - .95;
    float f = .5 * n3(q);
    q = q * 2.03 + vec3(0, Time * .02, 0);
    f += .25 * n3(q);
    if (oct > 2) { q *= 2.11; f += .125 * n3(q); }
    if (oct > 3) { q *= 2.17; f += .0625 * n3(q); q *= 2.2; f += .034 * n3(q); }
    return f * 3.1 - 1.85 + big - p.y * 1.05;
}
vec3 dusk(vec3 rd) {
    float y = rd.y, s = max(dot(rd, SUN), 0.);
    vec3 c = mix(vec3(.98, .50, .27), vec3(.40, .30, .46), smoothstep(-.02, .16, y));
    c = mix(c, vec3(.10, .145, .285), smoothstep(.08, .52, y));
    c = mix(c, vec3(.035, .055, .135), smoothstep(.45, 1., y));
    c += vec3(1., .56, .27) * (.38 * pow(s, 7.) + .45 * pow(s, 60.));
    c += vec3(1.3, 1.0, .72) * smoothstep(.99955, .9998, s) * 1.2;
    // high thin clouds
    if (y > .02) {
        vec2 q = rd.xz / (y + .12);
        float ci = smoothstep(.45, .95, fbm(q * vec2(.9, 2.6) + vec2(Time * .012, 3.), 5)) * smoothstep(.03, .2, y);
        c = mix(c, vec3(.92, .62, .52) * (.55 + .7 * pow(s, 4.)), ci * .55);
    }
    return c;
}
vec3 above(vec2 uv, float dith) {
    vec3 ro = vec3(0, 3.0 + .06 * sin(Time * .12), Time * .05), rd = normalize(vec3(uv.x, uv.y - .035, 1.3));
    vec3 sky = dusk(rd), c = vec3(0);
    float a = 0., top = 1.55, t = rd.y < 0. ? max((top - ro.y) / rd.y, 0.) : 1e4;
    float first = -1.;
    if (t < 70.) {
        t += dith * max(.09, .028 * t) * (Detail > 0 ? 1. : 2.2);
        for (int i = 0; i < (Detail > 0 ? 92 : 40); i++) {
            vec3 p = ro + rd * t;
            if (a > .985 || p.y < -2.4 || t > 75.) break;
            float d = puff(p, Detail == 0 ? 3 : t < 14. ? 5 : t < 30. ? 3 : 2);
            if (d > 0.) {
                if (first < 0.) first = t;
                float den = min(d, 1.), l = clamp((d - puff(p + SUN * .42 + vec3(0, .10, 0), 3)) / .75, 0., 1.);
                vec3 shade = mix(vec3(.205, .215, .37), vec3(.43, .37, .50), clamp(p.y * .55 + .55, 0., 1.));
                vec3 col = shade + vec3(1.02, .56, .34) * l * (.75 + .5 * pow(max(dot(rd, SUN), 0.), 6.)) + vec3(.16, .11, .12) * smoothstep(.2, 1.4, p.y);
                col = mix(col, dusk(normalize(vec3(rd.x, .012, rd.z))) * .9, 1. - exp(-sq(t * .0135)));
                float al = den * (Detail > 0 ? .52 : .8) * clamp(t * .4, 0., 1.);
                c += col * al * (1. - a);
                a += al * (1. - a);
            }
            t += max(.075, .026 * t) * (Detail > 0 ? 1. : 2.2);
        }
    }
    c += sky * (1. - a);
    c += vec3(.8, .85, 1.) * stars(rd, .1) * smoothstep(.22, .5, rd.y) * .5 * (1. - a);
    c = mix(c, vec3(.13, .11, .19), flock(uv, .20, .06) * .85);
    return c * .74;
}

#endif
#if SCENE == 2
// ---- a valley of blocks that goes through its day
const float SEA = 12.;
vec4 column(ivec2 c) { return texelFetch(Land, c & 511, 0) * 255.; }
int block(ivec3 c, vec4 k) {
    float y = float(c.y);
    if (y < k.r) return y < k.r - 1. ? (y < k.r - 4. ? 3 : 2) : k.r > 44. ? 6 : k.r <= SEA + 1. ? 5 : k.r > 36. ? 3 : 1;
    if (k.a > 100. && y < k.b - 1.) return 4;
    if (k.b > 0. && y >= k.g && y < k.b) return 7;
    return 0;
}
int walk(vec3 ro, vec3 rd, int steps, out float t, out vec3 n, out ivec3 c) {
    c = ivec3(floor(ro));
    vec3 inv = 1. / (abs(rd) + 1e-6), side = (sign(rd) * (vec3(c) - ro) + sign(rd) * .5 + .5) * inv;
    ivec3 st = ivec3(sign(rd));
    n = vec3(0);
    t = 0.;
    for (int i = 0; i < steps; i++) {
        vec3 m = step(side, side.yzx) * step(side, side.zxy);
        t = dot(m, side);
        side += m * inv;
        c += ivec3(m) * st;
        n = -m * sign(rd);
        if (c.y > 74 && rd.y >= 0.) return 0;
        if (c.y < 0) return 3;
        if (c.y < 74) { int b = block(c, column(c.xz)); if (b > 0) return b; }
    }
    return -1;
}
vec3 sunDir() { float a = Time * .028 - .42; return normalize(vec3(-cos(a) * .85, sin(a), .42)); }
vec3 heaven(vec3 rd, vec3 sd, bool full) {
    float up = sd.y, day = smoothstep(-.10, .28, up), gold = exp(-sq((up - .04) / .17)), y = max(rd.y, 0.), s = max(dot(rd, sd), 0.);
    vec3 c = mix(mix(vec3(.030, .044, .092), vec3(.62, .74, .86), day), mix(vec3(.007, .011, .032), vec3(.17, .34, .66), day), pow(clamp(y * 1.6, 0., 1.), .62));
    c = mix(c, vec3(.94, .52, .30), gold * (.65 * exp(-y * 6.) * (.35 + .65 * pow(s, 2.)) + .06));
    c += vec3(1., .72, .42) * (.22 * pow(s, 12.) + .5 * pow(s, 260.)) * smoothstep(-.12, .05, up);
    if (full) {
        c += vec3(1.5, 1.25, .95) * smoothstep(.9990, .9994, s);
        c += vec3(.9, .94, 1.) * smoothstep(.9992, .9995, dot(rd, -sd)) * (1. - day) + vec3(.8, .87, 1.) * stars(rd, .16) * (1. - day) * smoothstep(.0, .2, rd.y);
    }
    if (rd.y > .015) {
        float t = 78. / rd.y;
        vec2 p = rd.xz * t + vec2(Time * 1.6, 0);
        float d = fbm(p * .0085, 5), k = smoothstep(.47, .64, d);
        float under = smoothstep(.50, .75, d + .10 * (fbm(p * .0085 + sd.xz * .22, 3) - .4));
        vec3 col = mix(mix(vec3(.05, .06, .10), vec3(.97, .97, .98), day), mix(vec3(.02, .025, .05), vec3(.60, .66, .76), day), under);
        col = mix(col, mix(vec3(1., .62, .42), vec3(.47, .33, .42), under), gold * .8);
        c = mix(c, col, k * .9 * exp(-t * .0011) * smoothstep(.015, .07, rd.y));
    }
    return c;
}
vec3 skin(int b, vec3 p, vec3 n, ivec3 c) {
    vec2 q = abs(n.y) > .5 ? p.xz : abs(n.x) > .5 ? p.zy : p.xy;
    vec2 px = floor(q * 16.);
    // the grain of a block goes once it is smaller than a pixel
    float g = mix(.5, hs(px + vec2(c.y * 7 + b * 131, 3)), fine), g2 = mix(.5, hs(floor(q * 8.) + vec2(b * 71, c.y)), fine);
    float field = n2(vec2(c.xz) * .06);
    vec3 grass = mix(vec3(.17, .29, .075), vec3(.32, .38, .11), field);
    if (b == 1) {
        if (n.y > .5) return grass * (.78 + .42 * g);
        return fract(p.y) > .80 - .12 * mix(.5, hs(vec2(px.x, c.z)), fine) ? grass * (.62 + .4 * g) : vec3(.29, .19, .12) * (.72 + .5 * g2);
    }
    if (b == 2) return vec3(.29, .19, .12) * (.72 + .5 * g2);
    if (b == 3) return vec3(.27, .27, .28) * (.70 + .5 * mix(g, g2, .6));
    if (b == 4) return vec3(.20, .14, .085) * (.6 + .6 * mix(.5, hs(vec2(px.x, floor(px.y / 5.))), fine));
    if (b == 5) return vec3(.68, .60, .42) * (.88 + .2 * g);
    if (b == 6) return vec3(.86, .90, .95) * (.93 + .1 * g);
    return mix(vec3(.07, .15, .045), vec3(.13, .23, .06), field) * (.45 + .95 * g);
}
vec3 shadeBlock(int b, vec3 p, vec3 n, ivec3 c, vec3 sd, vec3 lightDir, vec3 light, vec3 amb, int shadowSteps) {
    vec3 base = skin(b, p + n * .001 * 0., n, c);
    float l = max(dot(n, lightDir), 0.), t;
    vec3 nn; ivec3 cc;
    if (l > 0. && shadowSteps > 0 && walk(p + n * .01 + lightDir * .01, lightDir, shadowSteps, t, nn, cc) > 0) l = 0.;
    // corners get less of the sky
    vec3 u = abs(n.y) > .5 ? vec3(1, 0, 0) : vec3(0, 1, 0), v = cross(n, u);
    vec3 f = p - (vec3(c) + .5);
    float a = dot(f, u) + .5, d = dot(f, v) + .5, ao = 0.;
    ivec3 out1 = c + ivec3(n), iu = ivec3(u), iv = ivec3(v);
    #define OCC(e) (block(e, column((e).xz)) > 0 ? 1. : 0.)
    ao += OCC(out1 + iu) * a * a + OCC(out1 - iu) * (1. - a) * (1. - a) + OCC(out1 + iv) * d * d + OCC(out1 - iv) * (1. - d) * (1. - d);
    float sky = .62 + .38 * n.y;
    return base * (light * l + amb * sky * (1. - .55 * min(ao, 1.)));
}
vec3 valley(vec2 uv, float dith) {
    vec3 sd = sunDir();
    float up = sd.y, day = smoothstep(-.10, .28, up), gold = exp(-sq((up - .04) / .17));
    vec3 ld = up > -.03 ? sd : -sd;
    vec3 light = up > -.03 ? mix(vec3(1.9, .92, .42), vec3(2.0, 1.85, 1.6), smoothstep(.04, .45, up)) * smoothstep(-.03, .10, up) : vec3(.11, .15, .27) * smoothstep(-.03, -.12, up);
    vec3 amb = mix(vec3(.050, .070, .135), vec3(.44, .56, .74), day) + vec3(.12, .05, .02) * gold;
    vec3 ro = vec3(256. + 2. * sin(Time * .05), 31. + .5 * sin(Time * .09), 30.), rd = normalize(vec3(uv.x + .03 * sin(Time * .035), uv.y - .07, 1.12));
    float t; vec3 n; ivec3 c;
    int b = walk(ro, rd, Detail > 0 ? 300 : 210, t, n, c);
    vec3 hz = heaven(normalize(vec3(rd.x, .02, rd.z)), sd, false), col;
    float tw = rd.y < 0. ? (SEA - .12 - ro.y) / rd.y : 1e5;
    bool wet = tw < 1e4 && (b <= 0 || tw < t) && column(ivec2(floor((ro + rd * tw).xz))).r < SEA;
    if (wet) {
        vec3 p = ro + rd * tw;
        vec2 q = p.xz * .55;
        float amp = .055 / (1. + tw * .022);
        vec3 wn = normalize(vec3(amp * (n2(q + Time * .6) + .5 * n2(q * 2.7 - Time * .8) - .75), 1., amp * 1.8 * (n2(q + 30. - Time * .5) + .5 * n2(q * 2.3 + Time * .9) - .75)));
        vec3 r = reflect(rd, wn);
        r.y = abs(r.y) + .001;
        vec3 rn; ivec3 rc; float rt;
        fine = 0.;
        int rb = Detail > 0 ? walk(p + vec3(0, .15, 0), r, 90, rt, rn, rc) : 0;
        vec3 s = rb > 0 ? mix(shadeBlock(rb, p + vec3(0, .15, 0) + r * rt, rn, rc, sd, ld, light, amb, 0), hz, 1. - exp(-(tw + rt) * .0045)) : heaven(r, sd, false);
        float f = .08 + .92 * pow(1. - max(dot(-rd, wn), 0.), 4.), deep = SEA - column(ivec2(floor(p.xz))).r;
        vec3 body = mix(vec3(.10, .26, .26), vec3(.018, .075, .115), clamp(deep * .22, 0., 1.)) * (amb + light * .22);
        col = mix(body, s, f) + light * pow(max(dot(r, ld), 0.), 220.) * 1.4;
        t = tw;
    } else if (b > 0) {
        vec3 p = ro + rd * t;
        fine = smoothstep(62., 16., t / max(.35, abs(dot(rd, n))));
        col = shadeBlock(b, p, n, c, sd, ld, light, amb, Detail > 0 ? 74 : 30);
    } else { col = heaven(rd, sd, true); t = 1e5; }
    if (t < 1e4) {
        float fog = 1. - exp(-pow(t * .0032, 1.7));
        float low = .22 * (.3 + .7 * gold + .4 * (1. - day)) * exp(-max((ro + rd * t).y - SEA, 0.) * .16) * smoothstep(20., 120., t);
        col = mix(col, hz, clamp(fog + low, 0., 1.));
    } else {
        col = mix(col, vec3(.10, .11, .14), flock(uv, .22, .05) * .8 * day);
        col += vec3(.85, .9, 1.) * meteor(uv, 11.) * (1. - day);
    }
    // fireflies come with the night
    float dark = smoothstep(.02, -.10, up);
    if (dark > 0.) for (int i = 0; i < 16; i++) {
        float k = float(i);
        vec2 at = vec2(hs(vec2(k, 1)) * 2. - 1., -.12 - .32 * hs(vec2(k, 2))) + .05 * vec2(sin(Time * .31 + k * 2.1), cos(Time * .23 + k * 1.3));
        col += vec3(.95, .85, .35) * dark * exp(-length(uv - at) * 330.) * 1.6 * smoothstep(-.2, .9, sin(Time * (.7 + hs(vec2(k, 3))) + k * 5.));
    }
    return col * .78;
}

#endif

void main() {
#if SCENE == 3
    fragColor = intoEight(bake((gl_FragCoord.xy / vec2(BAKED) - vec2(.5, 0)) * LAND));
#else
    vec2 uv = (gl_FragCoord.xy + Jitter - .5 * Size) / Size.y;
    float dith = hs(gl_FragCoord.xy + floor(mod(Time * 24., 64.)) * 17.);
#if SCENE == 0
    vec3 c = lake(uv, dith);
#elif SCENE == 1
    vec3 c = above(uv, dith);
#else
    vec3 c = valley(uv, dith);
#endif
    c = c * (2.51 * c + .03) / (c * (2.43 * c + .59) + .14);
    c = pow(clamp(c, 0., 1.), vec3(.4545));
    c = mix(vec3(dot(c, vec3(.3, .59, .11))), c, .94);
    c *= 1. - .16 * dot(uv, uv);
    // the picture keeps eight bits: without a random rounding a small share would never move it, and the sky would show steps
    c += (hs(gl_FragCoord.xy * vec2(1, 3) + Jitter * 977.) - .5) / (255. * Share);
    fragColor = vec4(c, Share);
#endif
}
