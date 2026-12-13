package com.bodycam.mobile

object ShaderSources {

    const val SCENE_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;
layout(location = 3) in vec3 aTangent;

uniform mat4 uModel;
uniform mat4 uViewProj;
uniform mat3 uNormalMatrix;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vTangent;
out vec2 vTexCoord;

void main() {
    vec4 worldPos = uModel * vec4(aPos, 1.0);
    vWorldPos = worldPos.xyz;
    vNormal = normalize(uNormalMatrix * aNormal);
    vTangent = normalize(uNormalMatrix * aTangent);
    vTexCoord = aTexCoord;
    gl_Position = uViewProj * worldPos;
}
"""

    const val SCENE_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vTangent;
in vec2 vTexCoord;

uniform sampler2D uAlbedoMap;
uniform sampler2D uNormalMap;
uniform sampler2D uRoughMap;

uniform vec3 uCamPos;
uniform vec3 uFlashPos;
uniform vec3 uFlashDir;
uniform float uFlashEnabled;

uniform vec3 uMuzzlePos;
uniform float uMuzzleIntensity;

uniform vec3 uEnemyFlashPos;
uniform float uEnemyFlashIntensity;

uniform vec3 uLightPos[4];
uniform vec3 uLightColor[4];

uniform vec3 uTint;
uniform float uMetallic;
uniform float uEmissive;
uniform float uNormalStrength;
uniform float uFogDensity;

out vec4 fragColor;

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float NdotH2 = NdotH * NdotH;
    float denom = (NdotH2 * (a2 - 1.0) + 1.0);
    return a2 / max(3.14159265 * denom * denom, 0.0001);
}

float geometrySchlickGGX(float NdotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return NdotV / max(NdotV * (1.0 - k) + k, 0.0001);
}

float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
    float NdotV = max(dot(N, V), 0.0);
    float NdotL = max(dot(N, L), 0.0);
    return geometrySchlickGGX(NdotV, roughness) * geometrySchlickGGX(NdotL, roughness);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 evalPBR(vec3 N, vec3 V, vec3 L, vec3 radiance, vec3 albedo, float roughness, float metallic) {
    float NdotL = max(dot(N, L), 0.0);
    if (NdotL <= 0.0) return vec3(0.0);

    vec3 H = normalize(V + L);
    vec3 F0 = mix(vec3(0.04), albedo, metallic);

    float NDF = distributionGGX(N, H, roughness);
    float G = geometrySmith(N, V, L, roughness);
    vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);

    vec3 spec = (NDF * G * F) / max(4.0 * max(dot(N, V), 0.0) * NdotL, 0.001);
    vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
    return (kD * albedo / 3.14159265 + spec) * radiance * NdotL;
}

void main() {
    vec3 albedo = texture(uAlbedoMap, vTexCoord).rgb * uTint;
    float roughSample = texture(uRoughMap, vTexCoord).r;
    float roughness = clamp(roughSample, 0.08, 0.96);

    if (uEmissive > 0.5) {
        fragColor = vec4(albedo * uEmissive, 1.0);
        return;
    }

    vec3 Nbase = normalize(vNormal);
    vec3 T = normalize(vTangent - dot(vTangent, Nbase) * Nbase);
    vec3 B = cross(Nbase, T);
    vec3 mapN = texture(uNormalMap, vTexCoord).xyz * 2.0 - 1.0;
    mapN.xy *= uNormalStrength;
    vec3 N = normalize(T * mapN.x + B * mapN.y + Nbase * mapN.z);

    vec3 V = normalize(uCamPos - vWorldPos);

    float heightAO = smoothstep(0.0, 0.45, vWorldPos.y) * 0.35 + 0.65;
    float ceilAO = smoothstep(4.6, 3.8, vWorldPos.y) * 0.25 + 0.75;
    float ao = heightAO * ceilAO;

    vec3 skyColor = vec3(0.11, 0.13, 0.16);
    vec3 groundColor = vec3(0.045, 0.048, 0.052);
    vec3 ambient = mix(groundColor, skyColor, N.y * 0.5 + 0.5) * albedo * ao * 1.15;

    float wetness = smoothstep(0.45, 0.12, roughness) * max(N.y, 0.0);
    vec3 R = reflect(-V, N);
    float skyMask = smoothstep(-0.1, 0.7, R.y);
    float fres = pow(1.0 - max(dot(N, V), 0.0), 4.0);
    ambient += skyColor * wetness * (0.25 + 0.75 * fres) * (0.6 + 1.4 * skyMask);

    vec3 Lo = vec3(0.0);

    for (int i = 0; i < 4; i++) {
        vec3 toLight = uLightPos[i] - vWorldPos;
        float dist = length(toLight);
        vec3 L = toLight / max(dist, 0.001);
        float downSpot = smoothstep(-0.15, 0.65, -L.y);
        float atten = (1.0 / (1.0 + 0.08 * dist + 0.025 * dist * dist)) * (0.35 + 0.65 * downSpot);
        Lo += evalPBR(N, V, L, uLightColor[i] * atten, albedo, roughness, uMetallic);
    }

    if (uFlashEnabled > 0.5) {
        vec3 toFlash = uFlashPos - vWorldPos;
        float fDist = length(toFlash);
        vec3 L = toFlash / max(fDist, 0.001);
        float theta = dot(-L, normalize(uFlashDir));
        float hotspot = smoothstep(0.86, 0.965, theta);
        float spill = smoothstep(0.62, 0.90, theta) * 0.42;
        float cone = clamp(hotspot + spill, 0.0, 1.25);
        float atten = 1.0 / (1.0 + 0.07 * fDist + 0.018 * fDist * fDist);
        vec3 flashColor = vec3(1.0, 0.97, 0.90) * 6.8 * cone * atten;
        Lo += evalPBR(N, V, L, flashColor, albedo, roughness, uMetallic);
    }

    if (uMuzzleIntensity > 0.01) {
        vec3 toMuzzle = uMuzzlePos - vWorldPos;
        float mDist = length(toMuzzle);
        vec3 L = toMuzzle / max(mDist, 0.001);
        float atten = 1.0 / (1.0 + 0.22 * mDist + 0.08 * mDist * mDist);
        vec3 muzzleColor = vec3(1.0, 0.64, 0.25) * (9.5 * uMuzzleIntensity) * atten;
        Lo += evalPBR(N, V, L, muzzleColor, albedo, roughness, uMetallic);
    }

    if (uEnemyFlashIntensity > 0.01) {
        vec3 toEFlash = uEnemyFlashPos - vWorldPos;
        float eDist = length(toEFlash);
        vec3 L = toEFlash / max(eDist, 0.001);
        float atten = 1.0 / (1.0 + 0.22 * eDist + 0.08 * eDist * eDist);
        vec3 eColor = vec3(1.0, 0.55, 0.20) * (8.0 * uEnemyFlashIntensity) * atten;
        Lo += evalPBR(N, V, L, eColor, albedo, roughness, uMetallic);
    }

    vec3 color = ambient + Lo;

    float viewDist = length(uCamPos - vWorldPos);
    float fogFactor = 1.0 - exp(-pow(viewDist * uFogDensity, 1.35));
    vec3 fogColor = vec3(0.055, 0.062, 0.070);
    color = mix(color, fogColor, clamp(fogFactor, 0.0, 0.92));

    fragColor = vec4(color, 1.0);
}
"""

    const val UNLIT_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;

uniform mat4 uModel;
uniform mat4 uViewProj;

void main() {
    gl_Position = uViewProj * uModel * vec4(aPos, 1.0);
}
"""

    const val UNLIT_FRAGMENT = """#version 300 es
precision highp float;

uniform vec4 uColor;
out vec4 fragColor;

void main() {
    fragColor = uColor;
}
"""

    const val POST_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aTexCoord;

out vec2 vUv;

void main() {
    vUv = aTexCoord;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    const val POST_FRAGMENT = """#version 300 es
precision highp float;

in vec2 vUv;

uniform sampler2D uSceneTex;
uniform float uTime;
uniform float uExposure;
uniform float uDamage;
uniform float uDistortion;
uniform vec2 uTexelSize;

out vec4 fragColor;

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

void main() {
    vec2 centered = vUv - 0.5;
    float r2 = dot(centered, centered);
    float barrel = 1.0 + uDistortion * r2 + (uDistortion * 0.35) * r2 * r2;
    vec2 fUv = centered * barrel * 0.92 + 0.5;

    if (fUv.x < 0.0 || fUv.x > 1.0 || fUv.y < 0.0 || fUv.y > 1.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    vec2 ab = centered * r2 * 0.022;
    float r = texture(uSceneTex, clamp(fUv + ab, 0.001, 0.999)).r;
    float g = texture(uSceneTex, fUv).g;
    float b = texture(uSceneTex, clamp(fUv - ab, 0.001, 0.999)).b;
    vec3 col = vec3(r, g, b);

    vec3 blur = (
        texture(uSceneTex, clamp(fUv + vec2(uTexelSize.x, 0.0), 0.001, 0.999)).rgb +
        texture(uSceneTex, clamp(fUv - vec2(uTexelSize.x, 0.0), 0.001, 0.999)).rgb +
        texture(uSceneTex, clamp(fUv + vec2(0.0, uTexelSize.y), 0.001, 0.999)).rgb +
        texture(uSceneTex, clamp(fUv - vec2(0.0, uTexelSize.y), 0.001, 0.999)).rgb
    ) * 0.25;
    col += (col - blur) * 0.32;

    vec3 bloom = max(blur - vec3(0.55), vec3(0.0)) * 0.45;
    col += bloom;

    col *= uExposure;
    col = acesToneMap(col);

    float luma = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(vec3(luma), col, 0.78);
    col *= vec3(0.96, 1.01, 1.03);
    col = pow(max(col, vec3(0.0)), vec3(0.95));

    float n = hash12(vUv * 950.0 + fract(uTime * 19.3) * 173.0) - 0.5;
    float shadowNoise = mix(0.075, 0.022, clamp(luma * 1.8, 0.0, 1.0));
    col += vec3(n * shadowNoise);

    float vig = smoothstep(0.78, 0.18, r2);
    col *= mix(0.42, 1.0, vig);

    if (uDamage > 0.01) {
        float edgeMask = smoothstep(0.08, 0.45, r2);
        col = mix(col, vec3(0.48, 0.02, 0.02), clamp(edgeMask * uDamage * 0.85, 0.0, 0.85));
    }

    float scan = sin(vUv.y * 720.0) * 0.008;
    col -= scan;

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
}
