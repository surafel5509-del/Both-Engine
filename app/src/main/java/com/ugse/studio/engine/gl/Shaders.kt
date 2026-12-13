package com.ugse.studio.engine.gl

/**
 * GLSL ES 3.00 shader sources.
 *
 * Lighting model: one directional light (with shadow map), up to 4 point/spot
 * lights additively, Blinn-Phong specular with PBR-ish roughness/metallic
 * remapping. Kept intentionally simple so it runs at 60 fps on low-end Mali/Adreno
 * GPUs while still looking like a real 3D engine.
 */
object Shaders {

    // ---------------------------------------------------------------- 3D lit

    const val MESH_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;
layout(location = 3) in vec4 aColor;

uniform mat4 uModel;
uniform mat4 uViewProjection;
uniform mat4 uLightSpace;
uniform mat3 uNormalMatrix;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec4 vColor;
out vec4 vLightSpacePos;

void main() {
    vec4 world = uModel * vec4(aPosition, 1.0);
    vWorldPos = world.xyz;
    vNormal = normalize(uNormalMatrix * aNormal);
    vUv = aTexCoord;
    vColor = aColor;
    vLightSpacePos = uLightSpace * world;
    gl_Position = uViewProjection * world;
}
"""

    const val MESH_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec4 vColor;
in vec4 vLightSpacePos;

uniform vec3 uCameraPos;
uniform vec4 uBaseColor;
uniform float uMetallic;
uniform float uRoughness;
uniform vec4 uEmissive;
uniform float uOpacity;
uniform int uUseTexture;
uniform sampler2D uTexture;
uniform int uUnlit;
uniform vec2 uTiling;

uniform vec3 uAmbientColor;
uniform float uAmbientIntensity;

uniform vec3 uLightDir;
uniform vec3 uLightColor;
uniform float uLightIntensity;
uniform int uCastShadow;
uniform sampler2D uShadowMap;
uniform float uShadowStrength;

uniform int uPointLightCount;
uniform vec3 uPointPositions[4];
uniform vec3 uPointColors[4];
uniform float uPointRanges[4];

uniform vec3 uFogColor;
uniform float uFogDensity;
uniform int uFogEnabled;

out vec4 fragColor;

float shadowFactor() {
    if (uCastShadow == 0) return 1.0;
    vec3 proj = vLightSpacePos.xyz / vLightSpacePos.w;
    proj = proj * 0.5 + 0.5;
    if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) return 1.0;
    float bias = 0.0015;
    float shadow = 0.0;
    vec2 texel = vec2(1.0 / 1024.0);
    for (int x = -1; x <= 1; ++x) {
        for (int y = -1; y <= 1; ++y) {
            float depth = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * texel).r;
            shadow += (proj.z - bias) > depth ? 0.0 : 1.0;
        }
    }
    shadow /= 9.0;
    return mix(1.0 - uShadowStrength, 1.0, shadow);
}

void main() {
    vec4 albedo = uBaseColor * vColor;
    if (uUseTexture == 1) {
        albedo *= texture(uTexture, vUv * uTiling);
    }
    if (albedo.a * uOpacity < 0.04) discard;

    if (uUnlit == 1) {
        fragColor = vec4(albedo.rgb, albedo.a * uOpacity);
        return;
    }

    vec3 n = normalize(vNormal);
    vec3 viewDir = normalize(uCameraPos - vWorldPos);
    vec3 lightDir = normalize(-uLightDir);

    float ndl = max(dot(n, lightDir), 0.0);
    float shadow = shadowFactor();
    float shininess = mix(4.0, 128.0, 1.0 - clamp(uRoughness, 0.0, 1.0));
    vec3 halfVec = normalize(lightDir + viewDir);
    float spec = pow(max(dot(n, halfVec), 0.0), shininess) * mix(0.06, 1.2, uMetallic);

    vec3 ambient = uAmbientColor * uAmbientIntensity;
    vec3 color = albedo.rgb * (ambient + uLightColor * uLightIntensity * ndl * shadow);
    color += uLightColor * spec * uLightIntensity * shadow * 0.6;

    for (int i = 0; i < 4; ++i) {
        if (i >= uPointLightCount) break;
        vec3 toLight = uPointPositions[i] - vWorldPos;
        float dist = length(toLight);
        float range = max(uPointRanges[i], 0.001);
        if (dist > range) continue;
        float atten = clamp(1.0 - (dist / range), 0.0, 1.0);
        atten *= atten;
        vec3 l = toLight / max(dist, 0.0001);
        float diff = max(dot(n, l), 0.0);
        vec3 h = normalize(l + viewDir);
        float s = pow(max(dot(n, h), 0.0), shininess) * mix(0.04, 0.9, uMetallic);
        color += uPointColors[i] * atten * (albedo.rgb * diff + s);
    }

    color += uEmissive.rgb * uEmissive.a;

    if (uFogEnabled == 1) {
        float dist = length(uCameraPos - vWorldPos);
        float fog = 1.0 - exp(-dist * uFogDensity);
        color = mix(color, uFogColor, clamp(fog, 0.0, 1.0));
    }

    fragColor = vec4(color, albedo.a * uOpacity);
}
"""

    const val DEPTH_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
uniform mat4 uModel;
uniform mat4 uLightSpace;
void main() {
    gl_Position = uLightSpace * uModel * vec4(aPosition, 1.0);
}
"""

    const val DEPTH_FRAGMENT = """#version 300 es
precision highp float;
void main() { }
"""

    // ------------------------------------------------------------------ 2D

    const val SPRITE_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
layout(location = 2) in vec2 aTexCoord;
layout(location = 3) in vec4 aColor;

uniform mat4 uModel;
uniform mat4 uViewProjection;
uniform vec2 uUvScale;
uniform vec2 uUvOffset;

out vec2 vUv;
out vec4 vColor;

void main() {
    vUv = aTexCoord * uUvScale + uUvOffset;
    vColor = aColor;
    gl_Position = uViewProjection * uModel * vec4(aPosition, 1.0);
}
"""

    const val SPRITE_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
in vec4 vColor;
uniform sampler2D uTexture;
uniform int uUseTexture;
uniform vec4 uTint;
out vec4 fragColor;
void main() {
    vec4 tex = vec4(1.0);
    if (uUseTexture == 1) tex = texture(uTexture, vUv);
    vec4 c = tex * uTint * vColor;
    if (c.a < 0.02) discard;
    fragColor = c;
}
"""

    // -------------------------------------------------------------- skybox

    const val SKY_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
uniform mat4 uViewProjection;
uniform mat4 uModel;
out vec3 vDir;
void main() {
    vDir = aPosition;
    vec4 pos = uViewProjection * uModel * vec4(aPosition, 1.0);
    gl_Position = pos.xyww; // force depth to 1.0
}
"""

    const val SKY_FRAGMENT = """#version 300 es
precision highp float;
in vec3 vDir;
uniform vec3 uTopColor;
uniform vec3 uBottomColor;
uniform float uIntensity;
out vec4 fragColor;
void main() {
    float h = clamp(normalize(vDir).y * 0.5 + 0.5, 0.0, 1.0);
    vec3 c = mix(uBottomColor, uTopColor, smoothstep(0.35, 0.85, h));
    fragColor = vec4(c * uIntensity, 1.0);
}
"""

    // ---------------------------------------------------------- particles

    const val PARTICLE_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
layout(location = 3) in vec4 aColor;
uniform mat4 uViewProjection;
uniform float uSize;
out vec4 vColor;
void main() {
    vColor = aColor;
    vec4 pos = uViewProjection * vec4(aPosition, 1.0);
    gl_Position = pos;
    gl_PointSize = clamp(uSize * 300.0 / max(pos.w, 0.1), 1.0, 64.0);
}
"""

    const val PARTICLE_FRAGMENT = """#version 300 es
precision highp float;
in vec4 vColor;
out vec4 fragColor;
void main() {
    vec2 d = gl_PointCoord - vec2(0.5);
    float r = length(d);
    if (r > 0.5) discard;
    float alpha = smoothstep(0.5, 0.1, r);
    fragColor = vec4(vColor.rgb, vColor.a * alpha);
}
"""

    // ------------------------------------------------------------ postproc

    const val POST_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
layout(location = 2) in vec2 aTexCoord;
out vec2 vUv;
void main() {
    vUv = aTexCoord;
    gl_Position = vec4(aPosition.xy, 0.0, 1.0);
}
"""

    const val POST_FRAGMENT = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uScene;
uniform float uExposure;
uniform float uSaturation;
uniform float uVignette;
uniform float uBloom;
out vec4 fragColor;

void main() {
    vec3 c = texture(uScene, vUv).rgb * uExposure;

    if (uBloom > 0.001) {
        vec3 bloom = vec3(0.0);
        vec2 texel = vec2(1.0 / 512.0);
        for (int x = -2; x <= 2; ++x) {
            for (int y = -2; y <= 2; ++y) {
                vec3 s = texture(uScene, vUv + vec2(float(x), float(y)) * texel * 2.5).rgb;
                if (s.r + s.g + s.b > 1.4) bloom += s;
            }
        }
        c += bloom * 0.04 * uBloom;
    }

    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(vec3(luma), c, uSaturation);

    if (uVignette > 0.001) {
        vec2 d = vUv - vec2(0.5);
        float v = 1.0 - dot(d, d) * uVignette * 2.2;
        c *= clamp(v, 0.0, 1.0);
    }

    fragColor = vec4(c, 1.0);
}
"""

    // ------------------------------------------------------------- gizmo

    const val LINE_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
layout(location = 3) in vec4 aColor;
uniform mat4 uViewProjection;
out vec4 vColor;
void main() {
    vColor = aColor;
    gl_Position = uViewProjection * vec4(aPosition, 1.0);
}
"""

    const val LINE_FRAGMENT = """#version 300 es
precision highp float;
in vec4 vColor;
out vec4 fragColor;
void main() { fragColor = vColor; }
"""
}
