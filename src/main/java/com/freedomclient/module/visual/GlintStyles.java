package com.freedomclient.module.visual;

import com.freedomclient.FreedomClient;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Efectos y colores del brillo de encantamiento (Visuals → Glint color, o la pestaña Packs → Enchant effects).
 * <ul>
 * <li>Textura: la de cada uno está en assets/freedomclient/textures/glint/&lt;nombre&gt;/item.png y armor.png
 * (tools/make_glints.py y tools/make_glint_styles.py). TextureManagerMixin la da en lugar de la de Minecraft cuando el
 * juego pide enchanted_glint_item.png o enchanted_glint_armor.png, así que cambiar de efecto es instantáneo.</li>
 * <li>Movimiento: hacia dónde se mueven los efectos con estilo, a qué velocidad y a qué tamaño se ven. Lo usa
 * TextureTransformMixin en vez del movimiento diagonal de Minecraft.</li>
 * </ul>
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

	private static final Identifier VANILLA_ITEM = Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png");
	private static final Identifier VANILLA_ARMOR = Identifier.withDefaultNamespace("textures/misc/enchanted_glint_armor.png");
	/** Texturas de cada efecto: [objetos, armadura]. */
	private static final Map<String, Identifier[]> TEXTURES = new HashMap<>();

	/** Efecto que se está probando en la página de efectos (al pasar el ratón por encima), o null. */
	private static volatile String preview;

	private GlintStyles() {
	}

	/** El efecto que se ve ahora: el que se está probando, o el elegido en Visuals ("Vanilla" si ninguno). */
	public static String current() {
		String trying = preview;
		return trying != null ? trying : VisualsModule.glintColor();
	}

	/** Prueba un efecto sin elegirlo (null para dejar de probar). */
	public static void preview(String style) {
		preview = style;
	}

	/** Si es uno de los efectos con movimiento propio (no un color). */
	public static boolean animated(String style) {
		return MOTIONS.containsKey(style);
	}

	/** Textura del efecto de ese tipo (objetos o armadura). */
	public static Identifier texture(String style, boolean armor) {
		Identifier[] pair = TEXTURES.computeIfAbsent(style, name -> {
			String folder = "textures/glint/" + name.toLowerCase(Locale.ROOT) + "/";
			return new Identifier[] {FreedomClient.id(folder + "item.png"), FreedomClient.id(folder + "armor.png")};
		});
		return pair[armor ? 1 : 0];
	}

	/**
	 * La textura que hay que dar cuando el juego pide {@code requested}: la del efecto que se ve si es la del brillo de
	 * Minecraft, o null para dejarla como está.
	 */
	public static Identifier redirect(Identifier requested) {
		boolean item = requested.equals(VANILLA_ITEM);
		if (!item && !requested.equals(VANILLA_ARMOR)) return null;
		String style = current();
		if (style.equals("Vanilla")) return null;
		return texture(style, !item);
	}

	/**
	 * Matriz de la textura del brillo para el efecto elegido, o null para dejar la de Minecraft (sin efecto o con un
	 * color). {@code vanillaScale} es la escala que usa Minecraft para ese tipo de brillo.
	 */
	public static Matrix4f matrix(float vanillaScale) {
		Motion motion = MOTIONS.get(current());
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
