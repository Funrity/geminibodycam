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

uniform vec3 uLightPos[6];
uniform vec3 uLightColor[6];
uniform int uLightCount;
uniform int uShadowQuality;

uniform vec3 uSkyColor;
uniform vec3 uGroundColor;
uniform vec3 uFogColor;
uniform float uCeilHeight;

uniform vec3 uTint;
uniform float uMetallic;
uniform float uEmissive;
uniform float uNormalStrength;
uniform float uFogDensity;
uniform float uAlpha;
uniform float uIsViewmodel;
uniform float uBloodStain;

out vec4 fragColor;

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float NdotH2 = NdotH * NdotH;
    float denom = (NdotH2 * (a2 - 1.0) + 1.0);
    return a2 / max(3.14159265 * denom * denom, 0.0005);
}

float geometrySchlickGGX(float NdotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return NdotV / max(NdotV * (1.0 - k) + k, 0.001);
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

    // Clamp specular energy to eliminate sparkling sub-pixel fireflies on close gunmetal
    vec3 spec = (NDF * G * F) / max(4.0 * max(dot(N, V), 0.0) * NdotL, 0.02);
    spec = min(spec, vec3(2.2));
    vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
    return (kD * albedo / 3.14159265 + spec) * radiance * NdotL;
}

void main() {
    vec3 albedo = texture(uAlbedoMap, vTexCoord).rgb * uTint;
    float roughSample = texture(uRoughMap, vTexCoord).r;
    float roughness = clamp(roughSample, uIsViewmodel > 0.5 ? 0.24 : 0.08, 0.96);

    if (uEmissive > 0.5) {
        fragColor = vec4(albedo * uEmissive, uAlpha);
        return;
    }

    // Realistic gunshot blood soaking on injured/fallen soldier clothing & armor
    if (uBloodStain > 0.02) {
        float stainPattern = clamp(sin(vTexCoord.x * 11.0 + vWorldPos.y * 5.0) * cos(vTexCoord.y * 9.0 - vWorldPos.x * 4.0) * 0.5 + 0.5, 0.0, 1.0);
        float mask = smoothstep(0.65 - uBloodStain * 0.58, 0.82 - uBloodStain * 0.45, stainPattern) * uBloodStain;
        albedo = mix(albedo, vec3(0.07, 0.005, 0.006), clamp(mask * 0.88, 0.0, 0.88));
        roughness = mix(roughness, 0.22, clamp(mask * 0.75, 0.0, 0.75));
    }

    vec3 Nbase = normalize(vNormal);
    vec3 T = vTangent - dot(vTangent, Nbase) * Nbase;
    float tLen = length(T);
    T = (tLen > 0.001) ? (T / tLen) : normalize(abs(Nbase.y) < 0.9 ? cross(vec3(0.0, 1.0, 0.0), Nbase) : cross(vec3(1.0, 0.0, 0.0), Nbase));
    vec3 B = cross(Nbase, T);
    vec3 mapN = texture(uNormalMap, vTexCoord).xyz * 2.0 - 1.0;
    mapN.xy *= uNormalStrength;
    vec3 N = normalize(T * mapN.x + B * mapN.y + Nbase * mapN.z);

    vec3 V = normalize(uCamPos - vWorldPos);

    float ao = 1.0;
    if (uShadowQuality >= 1 && uIsViewmodel < 0.5) {
        float heightAO = smoothstep(0.0, 0.48, vWorldPos.y) * 0.42 + 0.58;
        float ceilAO = (uCeilHeight > 0.5) ? (smoothstep(uCeilHeight, uCeilHeight - 0.90, vWorldPos.y) * 0.28 + 0.72) : 1.0;
        ao = heightAO * ceilAO;
        if (uShadowQuality >= 2) {
            float crevice = clamp(mapN.z * 0.65 + 0.35, 0.58, 1.0);
            ao *= crevice;
        }
    }

    vec3 ambient = mix(uGroundColor, uSkyColor, N.y * 0.5 + 0.5) * albedo * ao * (uIsViewmodel > 0.5 ? 1.55 : 1.15);

    if (uShadowQuality >= 1 && uIsViewmodel < 0.5) {
        float wetness = smoothstep(0.45, 0.10, roughness) * max(N.y, 0.0);
        vec3 R = reflect(-V, N);
        float skyMask = smoothstep(-0.1, 0.7, R.y);
        float fres = pow(1.0 - max(dot(N, V), 0.0), 4.0);
        ambient += uSkyColor * wetness * (0.28 + 0.72 * fres) * (0.65 + 1.45 * skyMask);
    }

    // Soft rim sheen on viewmodel weapon from environment so silhouette reads crisply in dark rooms
    if (uIsViewmodel > 0.5) {
        float rim = pow(1.0 - max(dot(N, V), 0.0), 3.2);
        ambient += (uSkyColor * 1.4 + vec3(0.06, 0.07, 0.08)) * rim * (0.25 + 0.55 * uMetallic);
    }

    vec3 Lo = vec3(0.0);

    for (int i = 0; i < 6; i++) {
        if (i >= uLightCount) break;
        vec3 toLight = uLightPos[i] - vWorldPos;
        float dist = length(toLight);
        vec3 L = toLight / max(dist, 0.001);
        float downSpot = smoothstep(-0.20, 0.65, -L.y);
        float shadowFactor = (uShadowQuality >= 2 && uIsViewmodel < 0.5) ? (0.45 + 0.55 * ao) : 1.0;
        float atten = (1.0 / (1.0 + 0.072 * dist + 0.020 * dist * dist)) * (0.35 + 0.65 * downSpot) * shadowFactor;
        Lo += evalPBR(N, V, L, uLightColor[i] * atten, albedo, roughness, uMetallic);
    }

    // Tactical flashlight illuminates world (prevent close-range self-blinding glitter on own weapon!)
    if (uFlashEnabled > 0.5) {
        if (uIsViewmodel > 0.5) {
            // Subtle realistic bounce fill light on weapon sides from flashlight spill
            vec3 bounceL = normalize(uFlashDir * 0.4 + vec3(0.0, 0.85, 0.0));
            Lo += evalPBR(N, V, bounceL, vec3(0.32, 0.31, 0.29), albedo, roughness, uMetallic);
        } else {
            vec3 toFlash = uFlashPos - vWorldPos;
            float fDist = max(length(toFlash), 0.45);
            vec3 L = toFlash / fDist;
            float theta = dot(-L, normalize(uFlashDir));
            float hotspot = smoothstep(0.86, 0.965, theta);
            float spill = smoothstep(0.60, 0.90, theta) * 0.44;
            float cone = clamp(hotspot + spill, 0.0, 1.25);
            float atten = 1.0 / (1.0 + 0.062 * fDist + 0.016 * fDist * fDist);
            vec3 flashColor = vec3(1.0, 0.97, 0.90) * 7.0 * cone * atten;
            Lo += evalPBR(N, V, L, flashColor, albedo, roughness, uMetallic);
        }
    }

    if (uMuzzleIntensity > 0.01) {
        vec3 toMuzzle = uMuzzlePos - vWorldPos;
        float mDist = max(length(toMuzzle), 0.55);
        vec3 L = toMuzzle / mDist;
        float atten = 1.0 / (1.0 + 0.24 * mDist + 0.09 * mDist * mDist);
        vec3 muzzleColor = vec3(1.0, 0.64, 0.25) * ((uIsViewmodel > 0.5 ? 3.5 : 9.0) * uMuzzleIntensity) * atten;
        Lo += evalPBR(N, V, L, muzzleColor, albedo, roughness, uMetallic);
    }

    if (uEnemyFlashIntensity > 0.01) {
        vec3 toEFlash = uEnemyFlashPos - vWorldPos;
        float eDist = max(length(toEFlash), 0.45);
        vec3 L = toEFlash / eDist;
        float atten = 1.0 / (1.0 + 0.22 * eDist + 0.08 * eDist * eDist);
        vec3 eColor = vec3(1.0, 0.55, 0.20) * (8.0 * uEnemyFlashIntensity) * atten;
        Lo += evalPBR(N, V, L, eColor, albedo, roughness, uMetallic);
    }

    vec3 color = ambient + Lo;

    if (uIsViewmodel < 0.5) {
        float viewDist = length(uCamPos - vWorldPos);
        float fogFactor = 1.0 - exp(-pow(viewDist * uFogDensity, 1.35));
        color = mix(color, uFogColor, clamp(fogFactor, 0.0, 0.93));
    }

    fragColor = vec4(color, uAlpha);
}
"""

    const val BLOOD_DECAL_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;

uniform mat4 uModel;
uniform mat4 uViewProj;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(mat3(uModel) * aNormal);
    vUv = aTexCoord;
    gl_Position = uViewProj * wp;
}
"""

    const val BLOOD_DECAL_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;

uniform sampler2D uBloodTex;
uniform vec3 uCamPos;
uniform vec3 uFlashPos;
uniform vec3 uFlashDir;
uniform float uFlashEnabled;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uWetness;
uniform float uOpacity;

out vec4 fragColor;

void main() {
    vec4 samp = texture(uBloodTex, vUv);
    float mask = samp.a * uOpacity;
    if (mask < 0.05) discard;

    // Realistic dark venous-to-coagulated crimson (never bright cartoon red)
    float thickness = samp.r;
    vec3 coagulated = vec3(0.032, 0.002, 0.0025);
    vec3 thinEdge = vec3(0.135, 0.007, 0.008);
    vec3 albedo = mix(thinEdge, coagulated, clamp(thickness * 1.15, 0.0, 1.0));

    vec3 N = normalize(vNormal);
    vec3 V = normalize(uCamPos - vWorldPos);

    vec3 color = albedo * 0.55;
    vec3 upL = normalize(vec3(0.15, 1.0, 0.1));
    vec3 upH = normalize(V + upL);
    float upSpec = pow(max(dot(N, upH), 0.0), 64.0) * 0.24 * uWetness;
    color += vec3(0.28, 0.12, 0.12) * upSpec;

    if (uFlashEnabled > 0.5) {
        vec3 toF = uFlashPos - vWorldPos;
        float dist = max(length(toF), 0.45);
        vec3 L = toF / dist;
        float theta = dot(-L, normalize(uFlashDir));
        float cone = clamp(smoothstep(0.62, 0.94, theta), 0.0, 1.0);
        float atten = 1.0 / (1.0 + 0.07 * dist + 0.02 * dist * dist);
        float NdotL = max(dot(N, L), 0.0);
        vec3 H = normalize(V + L);
        float spec = pow(max(dot(N, H), 0.0), mix(32.0, 128.0, uWetness)) * (0.35 + 0.75 * uWetness);
        color += (albedo * 2.1 * NdotL + vec3(0.85, 0.65, 0.65) * spec) * cone * atten;
    }

    float viewDist = length(uCamPos - vWorldPos);
    float fogFactor = 1.0 - exp(-pow(viewDist * uFogDensity, 1.35));
    color = mix(color, uFogColor, clamp(fogFactor, 0.0, 0.92));

    fragColor = vec4(color, clamp(mask, 0.0, 0.96));
}
"""

    const val PARTICLE_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
layout(location = 2) in float aSize;

uniform mat4 uViewProj;
uniform vec3 uCamPos;

out vec4 vColor;

void main() {
    vColor = aColor;
    vec4 clip = uViewProj * vec4(aPos, 1.0);
    gl_Position = clip;
    float dist = max(0.45, length(uCamPos - aPos));
    gl_PointSize = clamp((aSize * 240.0) / dist, 2.0, 48.0);
}
"""

    const val PARTICLE_FRAGMENT = """#version 300 es
precision highp float;

uniform sampler2D uParticleTex;
in vec4 vColor;
out vec4 fragColor;

void main() {
    float mask = texture(uParticleTex, gl_PointCoord).a;
    if (mask < 0.04) discard;
    fragColor = vec4(vColor.rgb, vColor.a * mask);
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
uniform float uLensBlood;
uniform float uDistortion;
uniform float uPostEnabled;
uniform float uBlurAmount;
uniform float uDesaturate;
uniform float uStressVignette;
uniform float uStaticGlitch;
uniform float uFadeBlack;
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

float lensDrop(vec2 uv, vec2 center, float radius) {
    vec2 d = (uv - center) * vec2(1.75, 1.0);
    return smoothstep(radius, radius * 0.35, length(d));
}

void main() {
    if (uPostEnabled < 0.5) {
        vec3 raw = texture(uSceneTex, vUv).rgb * uExposure;
        raw = acesToneMap(raw);
        float luma = dot(raw, vec3(0.299, 0.587, 0.114));
        raw = mix(raw, vec3(luma), clamp(uDesaturate, 0.0, 0.92));
        raw *= (1.0 - clamp(uFadeBlack, 0.0, 1.0));
        fragColor = vec4(raw, 1.0);
        return;
    }

    vec2 centered = vUv - 0.5;
    float r2 = dot(centered, centered);
    float barrel = 1.0 + uDistortion * r2 + (uDistortion * 0.35) * r2 * r2;
    vec2 fUv = centered * barrel * 0.92 + 0.5;

    if (fUv.x < 0.0 || fUv.x > 1.0 || fUv.y < 0.0 || fUv.y > 1.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    if (uStaticGlitch > 0.01) {
        float row = floor(vUv.y * 36.0);
        float shift = (hash12(vec2(row, floor(uTime * 28.0))) - 0.5) * 0.10 * uStaticGlitch;
        fUv.x = clamp(fUv.x + shift, 0.001, 0.999);
    }

    float dropMask = 0.0;
    if (uLensBlood > 0.02) {
        dropMask += lensDrop(vUv, vec2(0.18, 0.78), 0.065) * 0.85;
        dropMask += lensDrop(vUv, vec2(0.24, 0.70), 0.032) * 0.90;
        dropMask += lensDrop(vUv, vec2(0.82, 0.24), 0.058) * 0.85;
        dropMask += lensDrop(vUv, vec2(0.75, 0.32), 0.028) * 0.80;
        dropMask += lensDrop(vUv, vec2(0.14, 0.28), 0.048) * 0.75;
        dropMask += lensDrop(vUv, vec2(0.86, 0.74), 0.044) * 0.75;
        dropMask = clamp(dropMask * uLensBlood, 0.0, 0.9);
        fUv += vec2(dropMask * 0.008, -dropMask * 0.011);
    }

    vec2 ab = centered * r2 * (0.020 + uDamage * 0.016);
    float r = texture(uSceneTex, clamp(fUv + ab, 0.001, 0.999)).r;
    float g = texture(uSceneTex, clamp(fUv, 0.001, 0.999)).g;
    float b = texture(uSceneTex, clamp(fUv - ab, 0.001, 0.999)).b;
    vec3 col = vec3(r, g, b);

    float blurStep = 1.0 + uBlurAmount * 5.0;
    vec2 stepUv = uTexelSize * blurStep;
    vec3 blur = (
        texture(uSceneTex, clamp(fUv + vec2(stepUv.x, 0.0), 0.001, 0.999)).rgb +
        texture(uSceneTex, clamp(fUv - vec2(stepUv.x, 0.0), 0.001, 0.999)).rgb +
        texture(uSceneTex, clamp(fUv + vec2(0.0, stepUv.y), 0.001, 0.999)).rgb +
        texture(uSceneTex, clamp(fUv - vec2(0.0, stepUv.y), 0.001, 0.999)).rgb
    ) * 0.25;

    if (uBlurAmount > 0.02) {
        col = mix(col, blur, clamp(uBlurAmount * 0.82, 0.0, 0.85));
    } else {
        col += (col - blur) * 0.26;
    }

    vec3 bloom = max(blur - vec3(0.58), vec3(0.0)) * 0.38;
    col += bloom;

    col *= uExposure;
    col = acesToneMap(col);

    float luma = dot(col, vec3(0.299, 0.587, 0.114));
    float sat = clamp(0.80 - uDesaturate * 0.72, 0.08, 0.85);
    col = mix(vec3(luma), col, sat);
    col *= vec3(0.96, 1.01, 1.03);
    col = pow(max(col, vec3(0.0)), vec3(0.95));

    if (dropMask > 0.01) {
        col = mix(col, vec3(0.18, 0.006, 0.008), dropMask * 0.78);
    }

    float n = hash12(vUv * 950.0 + fract(uTime * 19.3) * 173.0) - 0.5;
    float shadowNoise = mix(0.068, 0.018, clamp(luma * 1.8, 0.0, 1.0));
    col += vec3(n * (shadowNoise + uStaticGlitch * 0.45));

    float vigInner = mix(0.18, 0.06, clamp(uStressVignette, 0.0, 1.0));
    float vigOuter = mix(0.78, 0.48, clamp(uStressVignette, 0.0, 1.0));
    float vig = smoothstep(vigOuter, vigInner, r2);
    col *= mix(0.36 - uStressVignette * 0.22, 1.0, vig);

    if (uDamage > 0.01) {
        float edgeMask = smoothstep(0.08, 0.45, r2);
        col = mix(col, vec3(0.42, 0.012, 0.012), clamp(edgeMask * uDamage * 0.82, 0.0, 0.82));
    }

    float scan = sin(vUv.y * 720.0) * 0.007;
    col -= scan;
    col *= (1.0 - clamp(uFadeBlack, 0.0, 1.0));

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
}
