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
	 * Cuánto más pequeño se dibuja que el brillo normal: así la banda de luz ocupa más o menos la mitad del arma o de la
	 * pieza de armadura cuando pasa, como en los packs de PvP. Objetos (escala 8 de Minecraft), objetos 3D como escudos
	 * y tridentes (0.5) y armaduras (0.16).
	 */
	private static final float ITEM_ZOOM = 4.0F;
	private static final float ENTITY_ZOOM = 1.5F;
	private static final float ARMOR_ZOOM = 3.0F;

	/**
	 * Las bandas de luz están dibujadas en horizontal; el giro las inclina y vy las hace pasar (positivo: hacia arriba).
	 * vx solo mueve el dibujo de dentro de la banda (las ondas de Aurora).
	 */
	private static final Map<String, Motion> MOTIONS = Map.of(
			// Barrido rosa claro que sube, con flores de cerezo que brotan al pasar la luz.
			"Blossom", new Motion(0.0, 0.16, 0.0F),
			// Barrido violeta oscuro y limpio, en diagonal y despacio.
			"Night", new Motion(0.0, 0.10, 25.0F),
			// Aurora que ondula de lado mientras sube despacio.
			"Aurora", new Motion(0.06, 0.06, 0.0F),
			// Escarcha que baja.
			"Frost", new Motion(0.0, -0.12, -20.0F),
			// Llamas que suben deprisa.
			"Ember", new Motion(0.0, 0.25, 0.0F),
			// Rayo que cruza en diagonal, rápido.
			"Storm", new Motion(0.0, 0.32, 35.0F));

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
