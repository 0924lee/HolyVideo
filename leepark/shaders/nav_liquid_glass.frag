// LeePark nav dock liquid glass — original edge-refraction shader (not derived
// from prism_ui / FlClash). Only a narrow rim band refracts; the interior uses
// one low-cost blur/tint sample and a subtle edge glow, closer to the host's
// liquid capsule lens.
#include <flutter/runtime_effect.glsl>

uniform vec2 u_size;
uniform float u_refract; // 0..1 edge refraction strength
uniform float u_rim;     // 0..1 edge highlight
uniform float u_tint_r;
uniform float u_tint_g;
uniform float u_tint_b;
uniform float u_tint_a;

uniform sampler2D u_texture_input;

out vec4 frag_color;

void main() {
  vec2 frag = FlutterFragCoord().xy;
  vec2 uv = frag / u_size;
#ifdef IMPELLER_TARGET_OPENGLES
  uv.y = 1.0 - uv.y;
#endif

  // Capsule SDF in pixels (stadium along x).
  vec2 p = (uv - 0.5) * u_size;
  float rr = min(u_size.x, u_size.y) * 0.5;
  vec2 q = abs(p) - vec2(max(u_size.x * 0.5 - rr, 0.0), 0.0);
  float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rr;
  float minSide = max(min(u_size.x, u_size.y), 1.0);
  float band = max(min(8.0, minSide * 0.125) / minSide, 0.015);
  float inside = clamp(-sd / minSide, 0.0, 1.0);
  float rimMask = 1.0 - smoothstep(0.0, band, inside);

  // Edge-only lens: warp falls off quickly toward the flat interior.
  vec2 fromCenter = uv - 0.5;
  float warp = u_refract * rimMask * rimMask * 0.085;
  vec2 sampleUV = uv - fromCenter * warp;
  vec4 c = texture(u_texture_input, sampleUV);

  // One extra edge-directed tap only inside the thin rim band.
  if (rimMask > 0.02) {
    vec2 px = 1.0 / u_size;
    vec2 n = normalize(fromCenter + vec2(1e-5));
    vec2 offset = n * px * 2.2 * rimMask;
    vec4 edgeSample = texture(
      u_texture_input,
      clamp(sampleUV + offset, vec2(0.0), vec2(1.0))
    );
    c = mix(c, edgeSample, rimMask * 0.35);
  }

  // Directional edge glow, no full-width top specular wash.
  c.rgb += vec3(pow(rimMask, 2.2) * u_rim * 0.55);
  c = mix(c, vec4(u_tint_r, u_tint_g, u_tint_b, 1.0), clamp(u_tint_a, 0.0, 0.72));
  frag_color = c;
}
