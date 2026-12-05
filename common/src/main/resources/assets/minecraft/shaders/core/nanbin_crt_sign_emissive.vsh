#version 150

// CRT 导视牌专用的「实体格式 + 无方向光」顶点着色器。
//
// 与 vanilla 的 rendertype_entity_translucent_emissive.vsh 的唯一区别：
// 这里 **不做** minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color)。
// 导视牌的法线来自朝向，一旦按法线做方向光衰减，朝北/朝南的牌面会被压到约 0.73，
// 白色底板就变成 #BABABA 的灰。顶点色原样透传后，牌面颜色等于设计值。
//
// 也不采样 lightmap（Sampler2 / UV2 完全不参与着色），因此夜间同样自发光。

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
	gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

	vertexDistance = length((ModelViewMat * vec4(Position, 1.0)).xyz);
	// 关键：不做 mix_light，不乘 lightmap。
	vertexColor = Color;
	texCoord0 = UV0;

	// UV1 / UV2 / Normal 只是为了占住实体顶点格式的属性位置（Location 3 / 4 / 5），
	// 着色时完全不参与，保持不引用即可（未使用的 in 变量是合法 GLSL）。
}
