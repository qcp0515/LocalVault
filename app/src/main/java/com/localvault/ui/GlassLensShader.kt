/*
   Copyright 2025 Kyant

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
 */

// Adapted for the LocalVault capsule navigation layer.
package com.localvault.ui


private const val RoundedRectSDF = """
float radiusAt(float2 centeredCoord, float4 radii) {
    if (centeredCoord.x >= 0.0) {
        if (centeredCoord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (centeredCoord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}"""

internal const val RoundedRectRefractionShaderString = """
uniform shader content;

uniform float2 size;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float dispersion;

$RoundedRectSDF

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);
    
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    float depth = max(-sd, 0.0);
    float2 sampleAt = coord;
    float3 rgb;
    if (depth < refractionHeight) {
        float band = 1.0 - depth / refractionHeight;
        float2 normal = gradSdRoundedRect(centeredCoord, halfSize, radius);
        // The old circular profile folded back on itself at the rim. With
        // smoothstep and a 0.26-band offset the normal slope stays >= 0.61.
        sampleAt += normal * (smoothstep(0.0, 1.0, band) * refractionAmount);
        // Fade dispersion out towards the centre. Only the page is sampled here.
        float2 split = normal * (dispersion * band * band);
        rgb = float3(content.eval(sampleAt + split).r, content.eval(sampleAt).g,
                     content.eval(sampleAt - split).b);
        // A narrow inner shade and opposing glints give the curved wall depth
        // even where there is no texture behind it to refract.
        float facing = dot(normal, float2(-0.60, -0.80));
        float lip = smoothstep(0.72, 0.97, band);
        float glint = smoothstep(0.85, 1.0, band) * (0.20 + 0.80 * facing * facing);
        rgb *= 1.0 - lip * (0.16 - 0.08 * facing);
        rgb = mix(rgb, float3(1.0), glint * (0.43 + 0.18 * facing));
    } else {
        rgb = content.eval(coord).rgb;
    }
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    return half4(clamp(mix(float3(luma), rgb, 1.18), 0.0, 1.0), 1.0);
}"""

// Magnify through the centre while keeping the meniscus near the actual scene coordinate.
// This distinct outer band can bend page text even when it sits beyond the stationary plate.
internal const val MovingCapsuleShader = """
uniform shader scene;
uniform float2 extent;
uniform float2 dockExtent;
uniform float4 lensTransform;
uniform float rimWidth;
uniform float strength;

half4 main(float2 xy) {
    float2 halfSize = extent * 0.5;
    float2 p = xy - halfSize;
    float radius = min(halfSize.x, halfSize.y);
    float2 spine = clamp(p, radius - halfSize, halfSize - radius);
    float2 outward = p - spine;
    float len = length(outward);
    float depth = max(radius - len, 0.0);
    float centre = smoothstep(0.0, rimWidth * 1.8, depth);
    float band = clamp(depth / rimWidth, 0.0, 1.0);
    float2 normal = outward / max(len, 0.001);
    // Taper the lens to the original pixels. An outward offset steeper than
    // the distance to the edge would repeat the last row of the source.
    float2 displacement = -p * (0.08 * centre)
        + normal * (rimWidth * 0.045 * sin(3.14159 * band));
    // Keep the dock wall fixed in pixels, even when the moving lens covers it.
    // Refraction resumes on both sides of the rim, including outside the dock.
    float2 pt = lensTransform.xy + halfSize + p * lensTransform.zw;
    float r = min(dockExtent.x, dockExtent.y) * 0.5;
    float2 axis = clamp(pt, float2(r), dockExtent - float2(r));
    float edge = abs(length(pt - axis) - r);
    float reach = length(displacement * lensTransform.zw);
    float safeStrength = smoothstep(0.0, max(rimWidth * 1.4, reach * 2.5), edge);
    float2 sampleAt = xy + strength * safeStrength * displacement;
    return scene.eval(clamp(sampleAt, float2(0.5), extent - float2(0.5)));
}
"""
