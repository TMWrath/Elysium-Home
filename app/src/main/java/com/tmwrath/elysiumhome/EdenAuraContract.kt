package com.tmwrath.elysiumhome

/** Canonical visual constants copied from edenAudio's EdenAuraBackground.kt. */
object EdenAuraContract {
    const val BASE = 0xFF02070D.toInt()
    const val C0 = 0xFF051B32.toInt()
    const val C1 = 0xFF0B2F4A.toInt()
    const val C2 = 0xFF071D33.toInt()
    const val C3 = 0xFF0B619A.toInt()
    const val ACCENT = 0xFF2A9DF4.toInt()
    const val RESOLUTION_FRACTION = 1f / 3f
    const val FRAME_MS = 33L
    const val STATIC_TIME_SECONDS = 8f
    const val BLUR_RADIUS_DP = 16f

    const val AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform float4 uBase;
uniform float4 uC0;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uAccent;
float hash(float2 p) { p = fract(p * float2(123.34, 345.45)); p += dot(p, p + 34.345); return fract(p.x * p.y); }
float noise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash(i); float b = hash(i + float2(1.0, 0.0));
    float c = hash(i + float2(0.0, 1.0)); float d = hash(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}
float fbm(float2 p) {
    float v = 0.0; float a = 0.5;
    for (int i = 0; i < 6; i++) { v += a * noise(p); p = p * 2.0 + float2(7.3, 1.7); a *= 0.5; }
    return v;
}
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / uSize.y; float t = uTime * 0.08; float2 p = uv * 2.2;
    float2 q = float2(fbm(p + float2(0.0, t)), fbm(p + float2(5.2, 1.3) - t * 0.6));
    float2 r = float2(fbm(p + 2.4 * q + float2(1.7, 9.2) + t * 0.4), fbm(p + 2.4 * q + float2(8.3, 2.8) - t * 0.4));
    float f = fbm(p + 3.0 * r); float density = smoothstep(0.08, 0.98, f);
    float vert = clamp(fragCoord.y / uSize.y, 0.0, 1.0);
    float m1 = clamp(r.x * 1.25 + q.x * 0.10, 0.0, 1.0);
    float m2 = clamp(vert * 0.55 + r.y * 0.55, 0.0, 1.0); float m3 = clamp(f * 1.2 - 0.15, 0.0, 1.0);
    float3 smokeA = mix(uC0.rgb, uC1.rgb, m1); float3 smokeB = mix(uC2.rgb, uC3.rgb, m2);
    float3 smoke = mix(smokeA, smokeB, m3); float colorLift = 0.62 + density * 0.38;
    float3 col = mix(uBase.rgb, smoke, density * colorLift); float core = density * density * density;
    col += uAccent.rgb * core * 0.40 * clamp(length(r) + 0.18, 0.0, 1.6);
    return half4(col, 1.0);
}
"""
}
