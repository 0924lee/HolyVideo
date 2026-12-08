// LeePark nav dock liquid glass — original simplified filter (not derived from
// prism_ui / FlClash). Samples the backdrop with edge-biased UV warp and a
// soft specular rim so a floating capsule reads as glass without full-page goo.
#include <flutter/runtime_effect.glsl>

uniform vec2 u_size;
uniform float u_refract; // 0..1 warp strength
uniform float u_rim;     // 0..1 rim highlight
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

  // Capsule-ish SDF in UV space (stadium along x).
  vec2 p = (uv - 0.5) * u_size;
  float rr = min(u_size.x, u_size.y) * 0.5;
  vec2 q = abs(p) - vec2(max(u_size.x * 0.5 - rr, 0.0), 0.0);
  float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rr;
  float edge = clamp(1.0 - (-sd) / max(rr * 0.55, 1.0), 0.0, 1.0);

  vec2 fromCenter = uv - 0.5;
  float warp = u_refract * edge * edge * 0.072;
  vec2 sampleUV = uv - fromCenter * warp;

  // Light multi-tap for a cheap frosted read under the warp.
  vec2 px = 1.0 / u_size;
  vec4 c = texture(u_texture_input, sampleUV);
  c += texture(u_texture_input, sampleUV + vec2(px.x * 2.1, 0.0));
  c += texture(u_texture_input, sampleUV - vec2(px.x * 2.1, 0.0));
  c += texture(u_texture_input, sampleUV + vec2(0.0, px.y * 2.1));
  c += texture(u_texture_input, sampleUV - vec2(0.0, px.y * 2.1));
  c *= 0.2;

  // Stronger top specular + edge rim so the upper half isn't "cut off".
  float top = pow(clamp(1.0 - uv.y * 1.55, 0.0, 1.0), 1.35);
  float rim = pow(edge, 1.85) * u_rim;
  c.rgb += vec3(rim * 0.95 + top * u_rim * 0.42);
  // Keep tint light so backdrop still reads through.
  c = mix(c, vec4(u_tint_r, u_tint_g, u_tint_b, 1.0), clamp(u_tint_a * 0.85, 0.0, 0.72));
  frag_color = c;
}
