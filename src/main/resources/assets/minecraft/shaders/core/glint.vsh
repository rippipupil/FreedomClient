#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Brillo de encantamiento de Minecraft con los efectos de FreedomClient (ver glint.fsh).

in vec3 Position;
in vec2 UV0;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec2 texCoord0;
// Modo y tiempo de los efectos de FreedomClient: la tercera columna de TextureMat, que Minecraft no usa porque
// multiplica una coordenada que siempre es 0 (ver GlintStyles.java). Con el brillo normal vale (0, 0, escala, 0).
flat out vec4 glintData;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    texCoord0 = (TextureMat * vec4(UV0, 0.0, 1.0)).xy;
    glintData = TextureMat[2];
}
