package com.freedomclient.module.visual;

import com.freedomclient.FreedomClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/**
 * Mapa del contorno de los objetos para los efectos de brillo que siguen la forma del objeto (Storm): una textura del
 * mismo tamaño que el atlas de objetos donde cada píxel dice qué es ese píxel del objeto que tiene debajo. El shader
 * del brillo (assets/minecraft/shaders/core/glint.fsh) la lee en vez de una textura de brillo normal y dibuja el
 * efecto con eso, así que se mueve por el contorno de cada objeto sin tener que saber cuál es.
 * <ul>
 * <li>Rojo: 255 en el contorno (los píxeles opacos que tocan uno transparente o el borde); en el interior, 64 más 16
 * por cada píxel que está del contorno (hasta 7, así que de 80 a 176).</li>
 * <li>Verde: en el contorno, por dónde va dando la vuelta (0 a 255); en el interior, lo lejos que está del contorno
 * (0 al lado, 255 en lo más hondo).</li>
 * <li>Azul: un número de cada objeto, para que no todos vayan a la vez.</li>
 * <li>Alfa: el ángulo del píxel alrededor del centro del objeto (0 a 255 es una vuelta).</li>
 * </ul>
 * Se hace al cargarse el atlas de objetos (TextureAtlasMixin) la primera vez que hace falta.
 */
public final class GlintItemMap {
	private static final Identifier ID = FreedomClient.id("glint/item_map");
	/** Direcciones de los 8 vecinos en el sentido de las agujas del reloj (y hacia abajo), empezando por la derecha. */
	private static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
	private static final int[] DY = {0, 1, 1, 1, 0, -1, -1, -1};
	/** Más grande que esto no se hace (el mapa ocuparía demasiado). */
	private static final int MAX_SIZE = 4096;

	private static List<TextureAtlasSprite> sprites;
	private static int width;
	private static int height;
	private static boolean built;
	private static boolean ready;

	private GlintItemMap() {
	}

	/** Se acaba de subir el atlas de objetos: el mapa se vuelve a hacer la próxima vez que haga falta. */
	public static void atlasUploaded(SpriteLoader.Preparations preparations) {
		sprites = List.copyOf(preparations.regions().values());
		width = preparations.width();
		height = preparations.height();
		built = false;
	}

	/** La textura del mapa, o null si no hay (todavía no se ha cargado el atlas, es demasiado grande o falló). */
	public static Identifier texture() {
		if (!built) {
			built = true;
			ready = build();
		}
		return ready ? ID : null;
	}

	private static boolean build() {
		List<TextureAtlasSprite> list = sprites;
		if (list == null || width <= 0 || height <= 0 || width > MAX_SIZE || height > MAX_SIZE) return false;
		long start = System.nanoTime();
		NativeImage image = new NativeImage(width, height, true);
		try {
			for (TextureAtlasSprite sprite : list) paint(image, sprite);
		} catch (RuntimeException e) {
			FreedomClient.LOGGER.warn("Could not make the glint map of the item atlas", e);
			image.close();
			return false;
		}
		DynamicTexture texture = new DynamicTexture(() -> "FreedomClient glint item map", image);
		texture.upload();
		Minecraft.getInstance().getTextureManager().register(ID, texture);
		FreedomClient.LOGGER.info("Glint item map: {}x{}, {} items in {} ms", width, height, list.size(), (System.nanoTime() - start) / 1_000_000);
		return true;
	}

	/** Pinta en el mapa el sprite de un objeto, en su sitio del atlas. */
	private static void paint(NativeImage image, TextureAtlasSprite sprite) {
		SpriteContents contents = sprite.contents();
		int w = contents.width();
		int h = contents.height();
		if (w <= 0 || h <= 0) return;
		boolean[] solid = new boolean[w * h];
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) solid[y * w + x] = !contents.isTransparent(0, x, y);

		boolean[] edge = new boolean[w * h];
		int edges = 0;
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			if (!solid[y * w + x]) continue;
			boolean border = x == 0 || y == 0 || x == w - 1 || y == h - 1
					|| !solid[y * w + x - 1] || !solid[y * w + x + 1] || !solid[(y - 1) * w + x] || !solid[(y + 1) * w + x];
			if (border) {
				edge[y * w + x] = true;
				edges++;
			}
		}
		if (edges == 0) return;

		float[] around = contour(edge, w, h, edges);
		int[] depth = depth(solid, edge, w, h);
		int deepest = 1;
		for (int d : depth) deepest = Math.max(deepest, d);
		int phase = Math.floorMod(contents.name().hashCode() * 31 + 7, 256);
		// Centro del objeto (de sus píxeles opacos), para el ángulo de cada píxel.
		double cx = 0;
		double cy = 0;
		int count = 0;
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (solid[y * w + x]) {
			cx += x;
			cy += y;
			count++;
		}
		cx /= count;
		cy /= count;

		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			int i = y * w + x;
			if (!solid[i]) continue;
			int red = edge[i] ? 255 : 64 + 16 * Math.min(depth[i], 7);
			int green = edge[i] ? Math.round(around[i] * 255.0F) : Math.round(255.0F * depth[i] / deepest);
			int angle = (int) Math.floorMod(Math.round((Math.atan2(y - cy, x - cx) / (2 * Math.PI) + 0.5) * 255.0), 256);
			image.setPixel(sprite.getX() + x, sprite.getY() + y, (angle << 24) | (red << 16) | (green << 8) | phase);
		}
	}

	/**
	 * Por dónde va cada píxel del contorno al darle la vuelta, de 0 a 1: se sigue el contorno desde el primer píxel de
	 * arriba girando siempre en el mismo sentido; si se corta (trozos sueltos), se salta al más cercano que quede.
	 */
	private static float[] contour(boolean[] edge, int w, int h, int count) {
		float[] around = new float[w * h];
		boolean[] seen = new boolean[w * h];
		int current = -1;
		for (int i = 0; i < edge.length && current < 0; i++) if (edge[i]) current = i;
		int direction = 0;
		for (int index = 0; index < count && current >= 0; index++) {
			seen[current] = true;
			around[current] = (float) index / count;
			int cx = current % w;
			int cy = current / w;
			int next = -1;
			// Primero hacia la izquierda de por donde venía y luego en el sentido de las agujas: así va pegado al borde.
			for (int k = 0; k < 8 && next < 0; k++) {
				int d = (direction + 6 + k) % 8;
				int nx = cx + DX[d];
				int ny = cy + DY[d];
				if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
				int n = ny * w + nx;
				if (edge[n] && !seen[n]) {
					next = n;
					direction = d;
				}
			}
			if (next < 0) {
				int best = Integer.MAX_VALUE;
				for (int i = 0; i < edge.length; i++) {
					if (!edge[i] || seen[i]) continue;
					int dx = i % w - cx;
					int dy = i / w - cy;
					if (dx * dx + dy * dy < best) {
						best = dx * dx + dy * dy;
						next = i;
					}
				}
			}
			current = next;
		}
		return around;
	}

	/** Lo lejos que está cada píxel opaco del contorno, en píxeles (0 en el contorno). */
	private static int[] depth(boolean[] solid, boolean[] edge, int w, int h) {
		int[] depth = new int[w * h];
		Arrays.fill(depth, -1);
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		for (int i = 0; i < edge.length; i++) if (edge[i]) {
			depth[i] = 0;
			queue.add(i);
		}
		while (!queue.isEmpty()) {
			int i = queue.poll();
			int x = i % w;
			int y = i / w;
			for (int d = 0; d < 8; d += 2) {
				int nx = x + DX[d];
				int ny = y + DY[d];
				if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
				int n = ny * w + nx;
				if (solid[n] && depth[n] < 0) {
					depth[n] = depth[i] + 1;
					queue.add(n);
				}
			}
		}
		for (int i = 0; i < depth.length; i++) if (depth[i] < 0) depth[i] = 0;
		return depth;
	}
}
