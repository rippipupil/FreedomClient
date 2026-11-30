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
 * <li>Colores (Red, Gold...): una textura lisa en assets/freedomclient/textures/glint/&lt;color&gt;/item.png y armor.png
 * (tools/make_glints.py), con el movimiento de Minecraft.</li>
 * <li>Efectos (Blossom, Night, Aurora, Frost, Ember, Storm, Void, Toxic): una serie de fotogramas de píxeles
 * frame_00.png, frame_01.png... (tools/glint_frames) que se van cambiando, en el estilo de píxeles del juego: cada píxel
 * del dibujo cae justo en un píxel de la armadura o del objeto, y si se mueve es de píxel en píxel. Casi todos los dibuja
 * además el shader del brillo, que es lo que se ve normalmente (los fotogramas quedan para cuando está Iris).</li>
 * </ul>
 * TextureManagerMixin da la textura que toca cuando el juego pide enchanted_glint_item.png o enchanted_glint_armor.png,
 * así que cambiar de efecto es instantáneo; TextureTransformMixin pone la matriz de los efectos en vez del movimiento
 * diagonal de Minecraft.
 */
public final class GlintStyles {
	/** Lado en píxeles de cada textura de brillo (los fotogramas de los efectos y los colores). */
	public static final int TEXTURE_SIZE = 64;

	/**
	 * Un efecto animado.
	 *
	 * @param vx        píxeles por segundo que se desliza hacia la izquierda
	 * @param vy        píxeles por segundo hacia arriba
	 * @param frames    cuántos fotogramas tiene
	 * @param perSecond fotogramas por segundo
	 * @param shader    si lo dibuja el shader del brillo en vez de poner los fotogramas encima (los fotogramas quedan
	 *                  para cuando el shader no es el de FreedomClient, con Iris), o null
	 */
	private record Effect(double vx, double vy, int frames, double perSecond, Shader shader) {
		Effect(double vx, double vy, int frames, double perSecond) {
			this(vx, vy, frames, perSecond, null);
		}
	}

	/**
	 * Modos del shader del brillo (assets/minecraft/shaders/core/glint.fsh) de un efecto en los objetos, en los objetos
	 * 3D (escudo, tridente) y en la armadura. Van en la tercera columna de la matriz de la textura (Minecraft no la usa:
	 * multiplica una coordenada que siempre es 0) junto con el tiempo en segundos y, en los objetos, el tamaño del atlas.
	 * 0 es el brillo normal de Minecraft.
	 *
	 * @param needsMap si en los objetos lee el mapa del contorno (GlintItemMap) en vez de la textura del brillo
	 */
	private record Shader(float item, float entity, float armor, boolean needsMap) {
	}

	/** Storm: nubes y rayos por el contorno de los objetos (1), solo el interior en los 3D (2) y la armadura (3). */
	private static final Shader STORM = new Shader(1.0F, 2.0F, 3.0F, true);
	/** Blossom: flores de cerezo de píxeles cayendo por los objetos (4) y por la armadura y los objetos 3D (5). */
	private static final Shader BLOSSOM = new Shader(4.0F, 5.0F, 5.0F, false);
	/** Frost: brillo helado con escarcha y avalanchas, y nieve menuda cayendo como lluvia (6 en los objetos, 7 en lo demás). */
	private static final Shader FROST = new Shader(6.0F, 7.0F, 7.0F, false);
	/** Night: cielo nocturno con estrellas que titilan y estrellas fugaces con estela (8 en los objetos, 9 en lo demás). */
	private static final Shader NIGHT = new Shader(8.0F, 9.0F, 9.0F, false);
	/**
	 * Void: morado con el borde girando que cada poco se retira hacia el centro, como un agujero negro, siguiendo el
	 * contorno de los objetos (10), en cuadros en los 3D (11) y en cada cara de la armadura (12).
	 */
	private static final Shader VOID = new Shader(10.0F, 11.0F, 12.0F, true);
	/** Toxic: piezas llenas de líquido radiactivo con olas, burbujas y vapores (13 en los objetos, 14 en lo demás). */
	private static final Shader TOXIC = new Shader(13.0F, 14.0F, 14.0F, false);

	private static final Map<String, Effect> EFFECTS = Map.of(
			// Rosa suave de base y flores de cerezo de píxeles cayendo por las piezas (en el shader). Los fotogramas, de
			// flores que brotan y se deshacen, son para cuando no está el shader.
			"Blossom", new Effect(0.0, 0.0, 48, 10.0, BLOSSOM),
			// Cielo nocturno con estrellas que titilan y alguna estrella fugaz que deja una estela (en el shader). Los
			// fotogramas, un cielo que se desliza con una estrella fugaz cada 3,2 s, son para cuando no está el shader.
			"Night", new Effect(1.0, 0.5, 32, 10.0, NIGHT),
			// Cortina de aurora que no se apaga, deslizándose un píxel cada dos segundos (4 s).
			"Aurora", new Effect(0.5, 0.0, 32, 8.0),
			// Nieve: brillo de encantamiento helado con escarcha, avalanchas suaves y nieve menuda cayendo como lluvia (en
			// el shader). Los fotogramas, de escarcha que crece y se derrite, son para cuando no está el shader.
			"Frost", new Effect(0.0, 0.0, 32, 10.0, FROST),
			// Fuego que trepa y baja desde la base de cada pieza, una llamarada cada 2 s. Quieto, para que las llamas
			// sigan saliendo de la fila de abajo de cada pieza.
			"Ember", new Effect(0.0, 0.0, 24, 12.0),
			// Nubes de tormenta que se desplazan un píxel por segundo, con cuatro descargas en 4 s. En los objetos, dos
			// nubes que dan vueltas por el contorno y sueltan rayos que lo recorren, con el interior azul eléctrico.
			"Storm", new Effect(1.0, 0.0, 40, 10.0, STORM),
			// Agujero negro morado que se traga el brillo hacia el centro y lo devuelve cada 4,2 s. Los fotogramas salen
			// del propio shader (tools/glint_frames/from_shader.js).
			"Void", new Effect(0.0, 0.0, 42, 10.0, VOID),
			// Líquido radiactivo verde que llena cada pieza, con olas, burbujas que revientan y vapores. Fotogramas
			// sacados del shader, igual que Void.
			"Toxic", new Effect(0.0, 0.0, 40, 10.0, TOXIC));

	private static final Identifier VANILLA_ITEM = Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png");
	private static final Identifier VANILLA_ARMOR = Identifier.withDefaultNamespace("textures/misc/enchanted_glint_armor.png");
	/** Texturas de cada color: [objetos, armadura]. */
	private static final Map<String, Identifier[]> COLOR_TEXTURES = new HashMap<>();
	/** Texturas de los fotogramas de cada efecto. */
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

	/** Si es uno de los efectos animados (no un color). */
	public static boolean animated(String style) {
		return EFFECTS.containsKey(style);
	}

	/** Textura de ese tipo (objetos o armadura); en los efectos, la del fotograma que toca ahora. */
	public static Identifier texture(String style, boolean armor) {
		Effect effect = EFFECTS.get(style);
		if (effect != null) {
			Identifier[] all = FRAME_TEXTURES.computeIfAbsent(style, name -> {
				Identifier[] ids = new Identifier[effect.frames()];
				for (int i = 0; i < ids.length; i++) {
					ids[i] = FreedomClient.id(String.format(Locale.ROOT, "textures/glint/%s/frame_%02d.png", name.toLowerCase(Locale.ROOT), i));
				}
				return ids;
			});
			return all[Math.floorMod((long) Math.floor(seconds() * effect.perSecond()), effect.frames())];
		}
		Identifier[] pair = COLOR_TEXTURES.computeIfAbsent(style, name -> {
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
		if (item) {
			Identifier map = outlineMap(style);
			if (map != null) return map;
		}
		return texture(style, !item);
	}

	/**
	 * El mapa del contorno de los objetos si el efecto lo usa y se puede, o null. Con Iris no: sus shaders no saben leerlo
	 * y se vería el mapa tal cual.
	 */
	private static Identifier outlineMap(String style) {
		Effect effect = EFFECTS.get(style);
		if (effect == null || effect.shader() == null || !effect.shader().needsMap() || IRIS) return null;
		return GlintItemMap.texture();
	}

	private static final boolean IRIS = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris");

	/**
	 * Matriz de la textura del brillo para el efecto que se ve, o null para dejar la de Minecraft (sin efecto o con un
	 * color). {@code vanillaScale} es la escala que usa Minecraft para ese tipo de brillo: 8 en los objetos, 0.5 en los
	 * objetos 3D como el escudo y 0.16 en la armadura.
	 * <p>
	 * Sin girar, movida de píxel en píxel y a la escala que hace que cada píxel del dibujo caiga en uno del modelo: la
	 * armadura usa una textura de 64 × 32 (coordenadas de 0 a 1 en los dos lados), los objetos 3D su propia textura de
	 * 64, y los objetos normales sus coordenadas en el atlas de objetos, que cambia de tamaño con los paquetes y los mods.
	 */
	public static Matrix4f matrix(float vanillaScale) {
		String style = current();
		Effect effect = EFFECTS.get(style);
		if (effect == null) return null;
		double seconds = seconds();
		Shader shader = IRIS ? null : effect.shader();
		if (shader != null) {
			float time = (float) (seconds % 3600.0);
			if (vanillaScale < 0.3F) {
				// Armadura: las coordenadas de su textura de 64 × 32 en un cuadro de 64 píxeles.
				return shaderMatrix(new Matrix4f().scale(1.0F, 0.5F, 1.0F), shader.armor(), time, 0, 0);
			}
			if (vanillaScale < 1.0F) {
				// Objetos 3D (escudo, tridente): las coordenadas de su propia textura, que no está en el atlas.
				return shaderMatrix(new Matrix4f(), shader.entity(), time, 0, 0);
			}
			if (!shader.needsMap() || outlineMap(style) != null) {
				// Objetos: las coordenadas del atlas tal cual, con su tamaño para saber en qué píxel se está.
				int[] atlas = itemAtlasSize();
				return shaderMatrix(new Matrix4f(), shader.item(), time, atlas[0], atlas[1]);
			}
		}
		float x = (float) (Math.floorMod((long) Math.floor(effect.vx() * seconds), TEXTURE_SIZE)) / TEXTURE_SIZE;
		float y = (float) (Math.floorMod((long) Math.floor(effect.vy() * seconds), TEXTURE_SIZE)) / TEXTURE_SIZE;
		float sx;
		float sy;
		if (vanillaScale >= 1.0F) {
			int[] atlas = itemAtlasSize();
			sx = (float) atlas[0] / TEXTURE_SIZE;
			sy = (float) atlas[1] / TEXTURE_SIZE;
		} else if (vanillaScale >= 0.3F) {
			sx = 1.0F;
			sy = 1.0F;
		} else {
			sx = 1.0F;
			sy = 0.5F;
		}
		return new Matrix4f().translation(x, y, 0.0F).scale(sx, sy, 1.0F);
	}

	/** La matriz con el modo del shader, el tiempo y el tamaño del atlas en la tercera columna (ver Shader). */
	private static Matrix4f shaderMatrix(Matrix4f matrix, float mode, float time, int width, int height) {
		return matrix.m20(mode).m21(time).m22(width).m23(height);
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
}
