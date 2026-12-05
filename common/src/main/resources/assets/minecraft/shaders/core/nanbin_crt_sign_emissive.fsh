#version 150

#moj_import <fog.glsl>

// CRT 导视牌专用片元着色器：texture * vertexColor * ColorModulator，不采样 lightmap。
uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;

out vec4 fragColor;

void main() {
	vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
	if (color.a < 0.1) {
		discard;
	}
	fragColor = color * linear_fog_fade(vertexDistance, FogStart, FogEnd);
}
