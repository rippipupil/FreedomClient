package com.freedomclient.module.visual;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import org.joml.Matrix4f;

import java.util.Map;

/**
 * Movimiento de los efectos de encantamiento con estilo (Visuals → Glint color: Blossom, Night...). Sus texturas son
 * los paquetes resourcepacks/glint_&lt;nombre&gt; (tools/make_glint_styles.py); aquí se decide hacia dónde se mueven, a qué
 * velocidad y a qué tamaño se ven. Lo usa TextureTransformMixin en vez del movimiento diagonal de Minecraft.
 */
public final class GlintStyles {
	/**
	 * @param vx    texturas por segundo hacia la derecha
	 * @param vy    texturas por segundo hacia arriba
	 * @param angle giro del dibujo, en grados
	 */
	private record Motion(double vx, double vy, float angle) {
	}

	/**
	 * Cuánto más pequeño se dibuja que el brillo normal (que se ve muy grande y borroso): con esto se ven las flores,
	 * las estrellas o los rayos enteros. Objetos (escala 8 de Minecraft), objetos 3D como escudos y tridentes (0.5) y
	 * armaduras (0.16).
	 */
	private static final float ITEM_ZOOM = 10.0F;
	private static final float ENTITY_ZOOM = 3.0F;
	private static final float ARMOR_ZOOM = 10.0F;

	private static final Map<String, Motion> MOTIONS = Map.of(
			// Flores rosas que brotan y suben a través del arma.
			"Blossom", new Motion(0.0, 0.08, 0.0F),
			// Noche limpia: estrellas que van a la deriva despacio.
			"Night", new Motion(0.018, 0.026, 10.0F),
			// Bandas de aurora que fluyen de lado.
			"Aurora", new Motion(0.05, 0.0, 0.0F),
			// Cristales de hielo que caen como nieve.
			"Frost", new Motion(0.02, -0.035, 0.0F),
			// Chispas que suben deprisa.
			"Ember", new Motion(0.0, 0.16, 0.0F),
			// Rayos que cruzan rápido.
			"Storm", new Motion(0.3, 0.05, 0.0F));

	private GlintStyles() {
	}

	/**
	 * Matriz de la textura del brillo para el efecto elegido, o null para dejar la de Minecraft (sin efecto o con un
	 * color). {@code vanillaScale} es la escala que usa Minecraft para ese tipo de brillo.
	 */
	public static Matrix4f matrix(float vanillaScale) {
		Motion motion = MOTIONS.get(VisualsModule.glintColor());
		if (motion == null) return null;
		// La opción de accesibilidad "Velocidad del brillo" también acelera o frena los efectos (0.5 es la normal).
		double speed = Minecraft.getInstance().options.glintSpeed().get() / 0.5;
		double seconds = Util.getMillis() / 1000.0 * speed;
		float x = (float) fract(-motion.vx() * seconds);
		float y = (float) fract(motion.vy() * seconds);
		float zoom = vanillaScale >= 1.0F ? ITEM_ZOOM : vanillaScale >= 0.3F ? ENTITY_ZOOM : ARMOR_ZOOM;
		return new Matrix4f().translation(x, y, 0.0F).rotateZ((float) Math.toRadians(motion.angle())).scale(vanillaScale * zoom);
	}

	private static double fract(double value) {
		return value - Math.floor(value);
	}
}
