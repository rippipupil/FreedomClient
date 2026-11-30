package com.freedomclient.module.visual;

import com.freedomclient.FreedomClient;
import com.freedomclient.mixin.accessor.TextureAtlasAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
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
 * (tools/make_glints.py y tools/make_glint_styles.py), o, en los animados (Blossom y Night), una serie de fotogramas
 * frame_00.png, frame_01.png... (tools/glint_frames) que se van cambiando. TextureManagerMixin la da en lugar de la de
 * Minecraft cuando el juego pide enchanted_glint_item.png o enchanted_glint_armor.png, así que cambiar de efecto es
 * instantáneo.</li>
 * <li>Movimiento: hacia dónde se mueven los efectos con estilo, a qué velocidad y a qué tamaño se ven. Lo usa
 * TextureTransformMixin en vez del movimiento diagonal de Minecraft.</li>
 * </ul>
 */
public final class GlintStyles {
	/**
	 * @param vx         texturas por segundo hacia la derecha
	 * @param vy         texturas por segundo hacia arriba
	 * @param angle      giro del dibujo, en grados
	 * @param itemZoom   cuánto más pequeño que el brillo normal se dibuja en los objetos (escala 8 de Minecraft)
	 * @param entityZoom lo mismo en los objetos 3D como escudos y tridentes (escala 0.5)
	 * @param armorZoom  lo mismo en la armadura (escala 0.16)
	 */
	private record Motion(double vx, double vy, float angle, float itemZoom, float entityZoom, float armorZoom, boolean pixels) {
		/** Con el tamaño de los barridos: la banda de luz ocupa más o menos la mitad del arma o de la pieza al pasar. */
		Motion(double vx, double vy, float angle) {
			this(vx, vy, angle, 4.0F, 1.5F, 3.0F, false);
		}

		/**
		 * En el estilo de píxeles del juego: cada píxel del dibujo (de PIXELS × PIXELS) cae justo en un píxel de la
		 * armadura o del objeto, y se mueve de píxel en píxel.
		 */
		static Motion pixels(double vx, double vy) {
			return new Motion(vx, vy, 0.0F, 0.0F, 0.0F, 0.0F, true);
		}
	}

	/** Lado en píxeles de los dibujos de los efectos en píxeles (tools/glint_frames). */
	private static final int PIXELS = 64;

	/**
	 * Efectos animados: una serie de fotogramas (frame_00.png, frame_01.png...) que se van cambiando, dibujados por
	 * tools/glint_frames. Los mismos para objetos y armadura.
	 */
	private record Frames(int count, double perSecond) {
	}

	/**
	 * Las bandas de luz están dibujadas en horizontal; el giro las inclina y vy las hace pasar (positivo: hacia arriba).
	 * vx solo mueve el dibujo de dentro de la banda (las ondas de Aurora).
	 */
	private static final Map<String, Motion> MOTIONS = Map.of(
			// Flores de cerezo que brotan, se abren y se deshacen en pétalos; la franja de luz que sube va en los fotogramas.
			"Blossom", Motion.pixels(0.0, 0.0),
			// Cielo nocturno que se desliza un píxel por segundo de lado y uno cada dos hacia arriba.
			"Night", Motion.pixels(-1.0 / PIXELS, 0.5 / PIXELS),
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

	/** Blossom: 4,8 s, con dos floraciones de cada flor. Night: 3,2 s, con la estrella fugaz al principio. */
	private static final Map<String, Frames> FRAMES = Map.of(
			"Blossom", new Frames(48, 10.0),
			"Night", new Frames(32, 10.0));
	/** Texturas de los fotogramas de cada efecto animado. */
	private static final Map<String, Identifier[]> FRAME_TEXTURES = new HashMap<>();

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

	/** Lado en píxeles de la textura del efecto (para dibujarla entera en la interfaz). */
	public static int textureSize(String style) {
		Motion motion = MOTIONS.get(style);
		return motion != null && !motion.pixels() ? 128 : PIXELS;
	}

	/** Textura del efecto de ese tipo (objetos o armadura); en los animados, la del fotograma que toca ahora. */
	public static Identifier texture(String style, boolean armor) {
		Frames frames = FRAMES.get(style);
		if (frames != null) {
			Identifier[] all = FRAME_TEXTURES.computeIfAbsent(style, name -> {
				Identifier[] ids = new Identifier[frames.count()];
				for (int i = 0; i < ids.length; i++) {
					ids[i] = FreedomClient.id(String.format(Locale.ROOT, "textures/glint/%s/frame_%02d.png", name.toLowerCase(Locale.ROOT), i));
				}
				return ids;
			});
			return all[(int) Math.floorMod((long) Math.floor(seconds() * frames.perSecond()), frames.count())];
		}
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
		double seconds = seconds();
		float x = (float) fract(-motion.vx() * seconds);
		float y = (float) fract(motion.vy() * seconds);
		if (motion.pixels()) return pixelMatrix(vanillaScale, x, y);
		float zoom = vanillaScale >= 1.0F ? motion.itemZoom() : vanillaScale >= 0.3F ? motion.entityZoom() : motion.armorZoom();
		return new Matrix4f().translation(x, y, 0.0F).rotateZ((float) Math.toRadians(motion.angle())).scale(vanillaScale * zoom);
	}

	/**
	 * Matriz de los efectos en píxeles: sin girar, movida de píxel en píxel y a la escala que hace que cada píxel del
	 * dibujo caiga en uno del modelo. La armadura usa una textura de 64 × 32 (coordenadas de 0 a 1 en los dos lados),
	 * los objetos 3D como el escudo su propia textura de 64, y los objetos normales sus coordenadas en el atlas de
	 * objetos, que cambia de tamaño con los paquetes y los mods.
	 */
	private static Matrix4f pixelMatrix(float vanillaScale, float x, float y) {
		float snappedX = (float) Math.floor(x * PIXELS) / PIXELS;
		float snappedY = (float) Math.floor(y * PIXELS) / PIXELS;
		float sx;
		float sy;
		if (vanillaScale >= 1.0F) {
			int[] atlas = itemAtlasSize();
			sx = (float) atlas[0] / PIXELS;
			sy = (float) atlas[1] / PIXELS;
		} else if (vanillaScale >= 0.3F) {
			sx = 1.0F;
			sy = 1.0F;
		} else {
			sx = 1.0F;
			sy = 0.5F;
		}
		return new Matrix4f().translation(snappedX, snappedY, 0.0F).scale(sx, sy, 1.0F);
	}

	/** Ancho y alto en píxeles del atlas de los objetos (1024 si todavía no está). */
	private static int[] itemAtlasSize() {
		var texture = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_ITEMS);
		if (texture instanceof TextureAtlasAccessor atlas && atlas.freedomclient$width() > 0) {
			return new int[] {atlas.freedomclient$width(), atlas.freedomclient$height()};
		}
		return new int[] {1024, 1024};
	}

	/**
	 * Segundos de los efectos: el reloj del juego por la opción de accesibilidad "Velocidad del brillo", que también
	 * acelera o frena los efectos (0.5 es la normal).
	 */
	private static double seconds() {
		double speed = Minecraft.getInstance().options.glintSpeed().get() / 0.5;
		return Util.getMillis() / 1000.0 * speed;
	}

	private static double fract(double value) {
		return value - Math.floor(value);
	}
}
