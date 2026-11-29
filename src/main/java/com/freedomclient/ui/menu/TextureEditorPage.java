package com.freedomclient.ui.menu;

import com.freedomclient.FreedomClient;
import com.freedomclient.pack.PackFiles;
import com.freedomclient.ui.ColorPicker;
import com.freedomclient.ui.Draw;
import com.freedomclient.ui.ScrollArea;
import com.freedomclient.ui.TextField;
import com.freedomclient.ui.Ui;
import com.freedomclient.ui.theme.ThemeManager;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Editor de texturas de un paquete (pestaña Packs → Edit): a la izquierda los objetos y bloques, en el centro la
 * textura a la resolución del paquete para dibujar píxel a píxel, y a la derecha las herramientas y los colores.
 * Al cambiar de textura o salir se guarda sola en el paquete; "Save" la guarda y recarga las texturas del juego.
 */
public class TextureEditorPage implements MenuPage {
	private static final int BAR = 14;
	private static final int ROW = 18;
	private static final int LIST_W = 150;
	private static final int PANEL_W = 112;
	/** Pasos de deshacer: 60, o menos si la textura es muy grande (cada paso guarda una copia entera). */
	private static final int MAX_UNDO_PIXELS = 4_000_000;

	private enum Tool {
		PENCIL("Pencil", "B"), ERASER("Eraser", "E"), FILL("Fill", "G"), PICKER("Picker", "I");

		final String label;
		final String key;

		Tool(String label, String key) {
			this.label = label;
			this.key = key;
		}
	}

	private final Path pack;
	private final String packId;
	private final String packName;
	private final int resolution;
	private final Runnable onClose;

	private final TextField search = new TextField(32);
	private final ScrollArea listScroll = new ScrollArea();
	private String folder = "item";
	private List<Identifier> textures = List.of();
	private String loadedFolder;
	private final Map<Identifier, Optional<int[]>> sizes = new HashMap<>();

	// La textura que se edita: píxeles ARGB, de ancho width y alto height (height = width * frames si es animada).
	private Identifier editing;
	private int width;
	private int height;
	private int frames = 1;
	private int frame;
	private int[] pixels;
	private final ArrayDeque<int[]> undo = new ArrayDeque<>();
	private final ArrayDeque<int[]> redo = new ArrayDeque<>();
	private boolean dirty;
	/** Hay texturas guardadas que el juego todavía no ha recargado. */
	private boolean needsReload;

	private Tool tool = Tool.PENCIL;
	private int color = 0xFFFF7EB6;
	private int brush = 1;
	private boolean mirror;
	private boolean grid = true;
	private final ColorPicker picker = new ColorPicker(() -> color, value -> color = value, true);
	private final List<Integer> recent = new ArrayList<>();
	private List<Integer> palette = List.of();

	private DynamicTexture texture;
	private Identifier textureId;
	private int textureSerial;
	private boolean fullUpload;
	private final List<Integer> changed = new ArrayList<>();

	private String status = "";
	private long statusUntil;
	private int hoverX = -1;
	private int hoverY = -1;

	public TextureEditorPage(Path pack, String packName, Runnable onClose) {
		this.pack = pack;
		this.packId = PackFiles.packId(pack);
		this.packName = packName;
		this.resolution = PackFiles.resolution(pack);
		this.onClose = onClose;
	}

	// ------------------------------------------------------------------ dibujo de la página

	@Override
	public void render(Ui ui, int x, int y, int w, int h) {
		if (!folder.equals(loadedFolder)) {
			loadedFolder = folder;
			textures = PackFiles.textures(folder);
			listScroll.reset();
		}
		uploadIfNeeded();
		if (paletteAt != 0 && System.currentTimeMillis() > paletteAt) {
			paletteAt = 0;
			refreshPalette();
		}
		renderBar(ui, x, y, w);
		int top = y + BAR + 6;
		int bodyH = h - BAR - 6;
		renderList(ui, x, top, LIST_W, bodyH);
		int panelX = x + w - PANEL_W;
		renderPanel(ui, panelX, top, PANEL_W, bodyH);
		int canvasX = x + LIST_W + 10;
		renderCanvas(ui, canvasX, top, panelX - 10 - canvasX, bodyH);
	}

	private void renderBar(Ui ui, int x, int y, int w) {
		int left = button(ui, "< Packs", x, y, false, true, this::close) + 6;
		String title = "Texture editor · " + packName + " · " + resolution + "x";
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(title, w / 2), left, y + 3, ThemeManager.text(), false);
		int right = x + w;
		right = rightButton(ui, dirty ? "Save" : "Saved", right, y, dirty, editing != null && (dirty || needsReload), this::saveAndReload);
		right = rightButton(ui, "Revert", right - 3, y, false, editing != null, this::revert);
		right = rightButton(ui, "Folder", right - 3, y, false, true, () -> Util.getPlatform().openPath(pack));
		if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
			int sw = ui.font.width(status);
			ui.g.drawString(ui.font, status, right - 8 - sw, y + 3, ThemeManager.accent(), false);
		}
	}

	/** Lista de objetos o bloques con su miniatura y buscador. */
	private void renderList(Ui ui, int x, int y, int w, int h) {
		int chipW = (w - 4) / 2;
		chip(ui, "Items", x, y, chipW, folder.equals("item"), () -> switchFolder("item"));
		chip(ui, "Blocks", x + chipW + 4, y, chipW, folder.equals("block"), () -> switchFolder("block"));
		search.render(ui, x, y + 17, w, 13, "Search...");
		int listY = y + 34;
		int listH = h - 34;
		Draw.panel(ui.g, x - 1, listY - 1, w + 2, listH + 2, ThemeManager.shade(), ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.5F));

		String query = search.getText().toLowerCase(Locale.ROOT).trim();
		List<Identifier> shown = query.isEmpty() ? textures
				: textures.stream().filter(id -> PackFiles.displayName(id).toLowerCase(Locale.ROOT).contains(query)).toList();
		int offset = listScroll.begin(ui, x, listY, w, listH);
		int first = Math.max(0, offset / ROW);
		int last = Math.min(shown.size(), (offset + listH) / ROW + 1);
		for (int i = first; i < last; i++) {
			Identifier id = shown.get(i);
			int rowY = listY + i * ROW - offset;
			boolean selected = id.equals(editing);
			boolean hovered = ui.hovered(x, rowY, w, ROW) && ui.hovered(x, listY, w, listH);
			if (selected || hovered) {
				ui.g.fill(x, rowY, x + w, rowY + ROW, selected ? ThemeManager.withAlpha(ThemeManager.accent(), 0.35F) : ThemeManager.cardHover());
			}
			thumbnail(ui, id, x + 2, rowY + 1, 16);
			String name = ui.font.plainSubstrByWidth(PackFiles.displayName(id), w - 24);
			ui.g.drawString(ui.font, name, x + 21, rowY + 5, selected ? ThemeManager.text() : ThemeManager.textMuted(), false);
			int clickTop = Math.max(rowY, listY);
			int clickBottom = Math.min(rowY + ROW, listY + listH);
			if (clickBottom > clickTop) {
				ui.click(x, clickTop, w, clickBottom - clickTop, (mx, my, b) -> {
					open(id);
					ui.playClick();
					return true;
				});
			}
		}
		if (shown.isEmpty()) {
			ui.g.drawString(ui.font, "Nothing matches.", x + 4, listY + 4, ThemeManager.textMuted(), false);
		}
		listScroll.end(ui, x, listY, w, listH, shown.size() * ROW);
	}

	/** Miniatura de una textura tal como se ve ahora (el primer fotograma si es animada). */
	private void thumbnail(Ui ui, Identifier id, int x, int y, int size) {
		Optional<int[]> dims = sizes.computeIfAbsent(id, PackFiles::currentSize);
		if (dims.isEmpty() || dims.get()[0] <= 0) return;
		int tw = dims.get()[0];
		int th = dims.get()[1];
		ui.g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0.0F, 0.0F, size, size, tw, Math.min(tw, th), tw, th);
	}

	private void renderCanvas(Ui ui, int x, int y, int w, int h) {
		hoverX = -1;
		hoverY = -1;
		if (editing == null) {
			String[] lines = {"Pick an item or block on the left to draw it", "at " + resolution + "x, the resolution of this pack.",
					"", "Left click: draw   Right click: pick a color", "Ctrl+Z: undo   Ctrl+Y: redo"};
			for (int i = 0; i < lines.length; i++) {
				int lw = ui.font.width(lines[i]);
				ui.g.drawString(ui.font, lines[i], x + (w - lw) / 2, y + h / 2 - 30 + i * 11, ThemeManager.textMuted(), false);
			}
			return;
		}
		int frameH = height / frames;
		int footer = frames > 1 ? 30 : 16;
		int cell = Math.max(1, Math.min(w / width, (h - footer) / frameH));
		int drawW = cell * width;
		int drawH = cell * frameH;
		int dx = x + (w - drawW) / 2;
		int dy = y + (h - footer - drawH) / 2;

		// Fondo de cuadros para ver los píxeles transparentes.
		ui.g.fill(dx - 2, dy - 2, dx + drawW + 2, dy + drawH + 2, ThemeManager.border());
		int square = Math.max(4, cell * Math.max(1, width / 8) / 2);
		for (int cy = 0; cy < drawH; cy += square) {
			for (int cx = 0; cx < drawW; cx += square) {
				boolean light = ((cx / square) + (cy / square)) % 2 == 0;
				ui.g.fill(dx + cx, dy + cy, dx + Math.min(drawW, cx + square), dy + Math.min(drawH, cy + square), light ? 0xFF4A4A52 : 0xFF3A3A40);
			}
		}
		ui.g.blit(RenderPipelines.GUI_TEXTURED, textureId, dx, dy, 0.0F, frame * frameH, drawW, drawH, width, frameH, width, height);

		if (grid && cell >= 6) {
			int line = 0x28FFFFFF;
			for (int gx = 1; gx < width; gx++) ui.g.fill(dx + gx * cell, dy, dx + gx * cell + 1, dy + drawH, line);
			for (int gy = 1; gy < frameH; gy++) ui.g.fill(dx, dy + gy * cell, dx + drawW, dy + gy * cell + 1, line);
		}

		if (ui.hovered(dx, dy, drawW, drawH)) {
			hoverX = (ui.mouseX - dx) / cell;
			hoverY = (ui.mouseY - dy) / cell;
			int size = tool == Tool.PENCIL || tool == Tool.ERASER ? brush : 1;
			int sx = hoverX - (size - 1) / 2;
			int sy = hoverY - (size - 1) / 2;
			ui.g.renderOutline(dx + sx * cell, dy + sy * cell, size * cell, size * cell, 0xFFFFFFFF);
			if (mirror) {
				int mx = width - 1 - hoverX - size / 2;
				ui.g.renderOutline(dx + mx * cell, dy + sy * cell, size * cell, size * cell, 0x88FFFFFF);
			}
		}

		ui.click(dx, dy, drawW, drawH, (mx, my, button) -> {
			int px = (int) ((mx - dx) / cell);
			int py = (int) ((my - dy) / cell);
			if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT || tool == Tool.PICKER) {
				pick(px, py);
				return true;
			}
			pushUndo();
			if (tool == Tool.FILL) {
				fill(px, py, color);
				strokeDone();
				return true;
			}
			int paint = tool == Tool.ERASER ? 0 : color;
			ui.startDrag((ddx, ddy) -> {
				int qx = (int) Math.floor((ddx - dx) / cell);
				int qy = (int) Math.floor((ddy - dy) / cell);
				dab(qx, qy, paint);
			}, mx, my);
			strokeDone();
			return true;
		});

		// Debajo: coordenadas y, si es animada, el fotograma.
		int infoY = dy + drawH + 5;
		String info = width + "x" + frameH + (hoverX >= 0 ? "   " + hoverX + ", " + hoverY : "");
		ui.g.drawString(ui.font, info, dx, infoY, ThemeManager.textMuted(), false);
		if (frames > 1) {
			String label = "Frame " + (frame + 1) + "/" + frames;
			int lw = ui.font.width(label);
			int fx = x + (w - lw) / 2;
			ui.g.drawString(ui.font, label, fx, infoY + 13, ThemeManager.text(), false);
			smallButton(ui, "<", fx - 18, infoY + 11, () -> frame = (frame + frames - 1) % frames);
			smallButton(ui, ">", fx + lw + 6, infoY + 11, () -> frame = (frame + 1) % frames);
		}
	}

	private void renderPanel(Ui ui, int x, int y, int w, int h) {
		int cursor = y;
		Tool[] tools = Tool.values();
		int toolW = (w - 4) / 2;
		for (int i = 0; i < tools.length; i++) {
			Tool t = tools[i];
			chip(ui, t.label, x + (i % 2) * (toolW + 4), cursor + (i / 2) * 15, toolW, tool == t, () -> tool = t);
		}
		cursor += 32;

		ui.g.drawString(ui.font, "Size", x, cursor + 3, ThemeManager.textMuted(), false);
		for (int size = 1; size <= 3; size++) {
			int s = size;
			chip(ui, Integer.toString(size), x + 28 + (size - 1) * 18, cursor, 15, brush == size, () -> brush = s);
		}
		cursor += 16;
		chip(ui, "Mirror", x, cursor, toolW, mirror, () -> mirror = !mirror);
		chip(ui, "Grid", x + toolW + 4, cursor, toolW, grid, () -> grid = !grid);
		cursor += 16;
		chip(ui, "Undo", x, cursor, toolW, false, this::undo);
		chip(ui, "Redo", x + toolW + 4, cursor, toolW, false, this::redo);
		cursor += 20;

		picker.render(ui, x, cursor);
		cursor += ColorPicker.HEIGHT + 2;
		ui.g.fill(x, cursor, x + 14, cursor + 10, ThemeManager.border());
		ui.g.fill(x + 1, cursor + 1, x + 13, cursor + 9, color);
		ui.g.drawString(ui.font, String.format("#%08X", color), x + 18, cursor + 1, ThemeManager.text(), false);
		cursor += 14;

		// Colores de la textura (los más usados) y los últimos que has usado.
		cursor = swatches(ui, "In this texture", palette, x, cursor, w);
		cursor = swatches(ui, "Recent", recent, x, cursor, w);

		// Vista previa a tamaño real y al doble.
		if (editing != null && cursor + 20 < y + h) {
			int frameH = height / frames;
			int big = Math.min(w, Math.min(64, y + h - cursor - 14));
			ui.g.drawString(ui.font, "Preview", x, cursor, ThemeManager.textMuted(), false);
			cursor += 10;
			ui.g.blit(RenderPipelines.GUI_TEXTURED, textureId, x, cursor, 0.0F, frame * frameH, width / Math.max(1, resolution / 16), frameH / Math.max(1, resolution / 16), width, frameH, width, height);
			ui.g.blit(RenderPipelines.GUI_TEXTURED, textureId, x + 24, cursor, 0.0F, frame * frameH, big, big * frameH / width, width, frameH, width, height);
		}
	}

	private int swatches(Ui ui, String title, List<Integer> colors, int x, int y, int w) {
		if (colors.isEmpty()) return y;
		ui.g.drawString(ui.font, title, x, y, ThemeManager.textMuted(), false);
		y += 10;
		int size = 11;
		int perRow = Math.max(1, (w + 2) / (size + 2));
		for (int i = 0; i < colors.size(); i++) {
			int c = colors.get(i);
			int sx = x + (i % perRow) * (size + 2);
			int sy = y + (i / perRow) * (size + 2);
			boolean hovered = ui.hovered(sx, sy, size, size);
			ui.g.fill(sx, sy, sx + size, sy + size, hovered ? 0xFFFFFFFF : ThemeManager.border());
			ui.g.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, c);
			ui.click(sx, sy, size, size, (mx, my, b) -> {
				color = c;
				return true;
			});
		}
		return y + ((colors.size() + perRow - 1) / perRow) * (size + 2) + 4;
	}

	// ------------------------------------------------------------------ botones

	private static int button(Ui ui, String label, int x, int y, boolean primary, boolean enabled, Runnable action) {
		int width = ui.font.width(label) + 12;
		boolean hovered = enabled && ui.hovered(x, y, width, BAR);
		int fill = primary ? (hovered ? ThemeManager.highlight() : ThemeManager.accent()) : hovered ? ThemeManager.cardHover() : ThemeManager.card();
		Draw.bevelPanel(ui.g, x, y, width, BAR, fill, primary ? ThemeManager.accent() : ThemeManager.border());
		int text = primary ? ThemeManager.onAccent() : enabled ? ThemeManager.text() : ThemeManager.textMuted();
		ui.g.drawString(ui.font, label, x + 6, y + 3, text, false);
		if (enabled) {
			ui.click(x, y, width, BAR, (mx, my, b) -> {
				action.run();
				ui.playClick();
				return true;
			});
		}
		return x + width;
	}

	private static int rightButton(Ui ui, String label, int right, int y, boolean primary, boolean enabled, Runnable action) {
		int width = ui.font.width(label) + 12;
		button(ui, label, right - width, y, primary, enabled, action);
		return right - width;
	}

	private static void chip(Ui ui, String label, int x, int y, int w, boolean selected, Runnable action) {
		boolean hovered = ui.hovered(x, y, w, 13);
		int fill = selected ? ThemeManager.accent() : hovered ? ThemeManager.cardHover() : ThemeManager.card();
		Draw.panel(ui.g, x, y, w, 13, fill, selected ? ThemeManager.highlight() : ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.4F));
		int lw = ui.font.width(label);
		ui.g.drawString(ui.font, label, x + (w - lw) / 2, y + 3, selected ? ThemeManager.onAccent() : ThemeManager.text(), false);
		ui.click(x, y, w, 13, (mx, my, b) -> {
			action.run();
			ui.playClick();
			return true;
		});
	}

	private static void smallButton(Ui ui, String label, int x, int y, Runnable action) {
		int w = ui.font.width(label) + 8;
		boolean hovered = ui.hovered(x, y, w, 12);
		Draw.panel(ui.g, x, y, w, 12, hovered ? ThemeManager.cardHover() : ThemeManager.card(), ThemeManager.border());
		ui.g.drawString(ui.font, label, x + 4, y + 2, ThemeManager.text(), false);
		ui.click(x, y, w, 12, (mx, my, b) -> {
			action.run();
			return true;
		});
	}

	// ------------------------------------------------------------------ teclado

	@Override
	public boolean keyPressed(int key, boolean control) {
		if (control && key == GLFW.GLFW_KEY_Z) {
			undo();
			return true;
		}
		if (control && key == GLFW.GLFW_KEY_Y) {
			redo();
			return true;
		}
		if (control && key == GLFW.GLFW_KEY_S) {
			saveAndReload();
			return true;
		}
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			close();
			return true;
		}
		for (Tool t : Tool.values()) {
			if (!control && key == GLFW.GLFW_KEY_A + (t.key.charAt(0) - 'A')) {
				tool = t;
				return true;
			}
		}
		return false;
	}

	// ------------------------------------------------------------------ edición

	private void switchFolder(String name) {
		folder = name;
	}

	/** Abre una textura para dibujarla (lo hace la lista; público para las pruebas). */
	public void open(Identifier id) {
		if (id.equals(editing)) return;
		saveIfDirty();
		NativeImage image;
		try {
			image = PackFiles.load(pack, id, resolution);
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not open the texture {}", id, e);
			status("Could not open this texture");
			return;
		}
		try (image) {
			editing = id;
			width = image.getWidth();
			height = image.getHeight();
			frames = height > width && height % width == 0 ? height / width : 1;
			frame = 0;
			pixels = new int[width * height];
			for (int py = 0; py < height; py++) {
				for (int px = 0; px < width; px++) pixels[py * width + px] = image.getPixel(px, py);
			}
		}
		undo.clear();
		redo.clear();
		dirty = false;
		createTexture();
		refreshPalette();
	}

	/** Textura de la GPU para enseñar el lienzo; se actualiza cuando cambian los píxeles. */
	private void createTexture() {
		var manager = Minecraft.getInstance().getTextureManager();
		if (textureId != null) manager.release(textureId);
		textureId = FreedomClient.id("texture_editor/canvas_" + (textureSerial++));
		texture = new DynamicTexture(() -> "FreedomClient texture editor", new NativeImage(width, height, true));
		manager.register(textureId, texture);
		fullUpload = true;
	}

	private void uploadIfNeeded() {
		if (texture == null || (!fullUpload && changed.isEmpty())) return;
		NativeImage image = texture.getPixels();
		if (image == null) return;
		if (fullUpload) {
			for (int i = 0; i < pixels.length; i++) image.setPixel(i % width, i / width, pixels[i]);
		} else {
			for (int i : changed) image.setPixel(i % width, i / width, pixels[i]);
		}
		changed.clear();
		fullUpload = false;
		texture.upload();
	}

	private void set(int x, int y, int argb) {
		int frameH = height / frames;
		if (x < 0 || y < 0 || x >= width || y >= frameH) return;
		int index = (frame * frameH + y) * width + x;
		if (pixels[index] == argb) return;
		pixels[index] = argb;
		changed.add(index);
		dirty = true;
	}

	private int get(int x, int y) {
		int frameH = height / frames;
		if (x < 0 || y < 0 || x >= width || y >= frameH) return 0;
		return pixels[(frame * frameH + y) * width + x];
	}

	/** Un toque del pincel (con su tamaño y, si está puesto, también al otro lado). */
	private void dab(int x, int y, int argb) {
		int size = brush;
		int sx = x - (size - 1) / 2;
		int sy = y - (size - 1) / 2;
		for (int py = sy; py < sy + size; py++) {
			for (int px = sx; px < sx + size; px++) {
				set(px, py, argb);
				if (mirror) set(width - 1 - px, py, argb);
			}
		}
	}

	/** Cubo de pintura: rellena la zona del mismo color (en el fotograma que se ve). */
	private void fill(int x, int y, int argb) {
		int target = get(x, y);
		if (target == argb) return;
		int frameH = height / frames;
		ArrayDeque<int[]> queue = new ArrayDeque<>();
		queue.add(new int[] {x, y});
		while (!queue.isEmpty()) {
			int[] p = queue.poll();
			if (p[0] < 0 || p[1] < 0 || p[0] >= width || p[1] >= frameH || get(p[0], p[1]) != target) continue;
			set(p[0], p[1], argb);
			queue.add(new int[] {p[0] + 1, p[1]});
			queue.add(new int[] {p[0] - 1, p[1]});
			queue.add(new int[] {p[0], p[1] + 1});
			queue.add(new int[] {p[0], p[1] - 1});
		}
		if (mirror) {
			int mx = width - 1 - x;
			if (get(mx, y) != argb) fill(mx, y, argb);
		}
	}

	/** Pinta un píxel del fotograma que se ve, como un toque del lápiz (para las pruebas). */
	public void drawPixel(int x, int y, int argb) {
		if (pixels == null) return;
		set(x, y, argb);
	}

	/** Guarda ya en el paquete (Save). */
	public void saveNow() {
		saveAndReload();
	}

	private void pick(int x, int y) {
		int picked = get(x, y);
		if ((picked >>> 24) == 0) return;
		color = picked;
		if (tool == Tool.PICKER) tool = Tool.PENCIL;
	}

	private void pushUndo() {
		undo.push(pixels.clone());
		int max = Math.max(8, Math.min(60, MAX_UNDO_PIXELS / Math.max(1, pixels.length)));
		while (undo.size() > max) undo.removeLast();
		redo.clear();
	}

	/** Al empezar un trazo: el color pasa a "Recent" y la paleta de la textura se recalcula en cuanto pase un momento. */
	private void strokeDone() {
		if (tool != Tool.ERASER) {
			recent.remove((Integer) color);
			recent.add(0, color);
			while (recent.size() > 8) recent.remove(recent.size() - 1);
		}
		paletteAt = System.currentTimeMillis() + 400;
	}

	/** Cuándo volver a calcular la paleta (mientras se dibuja no se hace en cada fotograma). */
	private long paletteAt;

	private void undo() {
		if (undo.isEmpty() || pixels == null) return;
		redo.push(pixels);
		pixels = undo.pop();
		dirty = true;
		fullUpload = true;
		refreshPalette();
	}

	private void redo() {
		if (redo.isEmpty() || pixels == null) return;
		undo.push(pixels);
		pixels = redo.pop();
		dirty = true;
		fullUpload = true;
		refreshPalette();
	}

	private void refreshPalette() {
		if (pixels == null) {
			palette = List.of();
			return;
		}
		Map<Integer, Integer> counts = new LinkedHashMap<>();
		for (int p : pixels) {
			if ((p >>> 24) != 0) counts.merge(p, 1, Integer::sum);
		}
		palette = counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(18).map(Map.Entry::getKey).toList();
	}

	private void revert() {
		if (editing == null) return;
		Identifier id = editing;
		editing = null;
		dirty = false;
		open(id);
		status("Changes undone");
	}

	// ------------------------------------------------------------------ guardar

	private boolean saveIfDirty() {
		if (editing == null || !dirty) return true;
		try (NativeImage image = new NativeImage(width, height, true)) {
			for (int i = 0; i < pixels.length; i++) image.setPixel(i % width, i / width, pixels[i]);
			PackFiles.save(pack, editing, image);
			dirty = false;
			needsReload = true;
			sizes.remove(editing);
			status("Saved in the pack");
			return true;
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not save {} in {}", editing, pack, e);
			status("Could not save: " + e.getMessage());
			return false;
		}
	}

	/** Guarda y recarga las texturas del juego si el paquete está puesto, para verlo ya en el mundo. */
	private void saveAndReload() {
		if (!saveIfDirty()) return;
		reloadIfActive();
	}

	private void reloadIfActive() {
		if (!needsReload) return;
		needsReload = false;
		Minecraft client = Minecraft.getInstance();
		if (client.getResourcePackRepository().getSelectedIds().contains(packId)) {
			sizes.clear();
			client.reloadResourcePacks();
			status("Reloading textures...");
		} else {
			status("Saved. Turn the pack on to see it in game");
		}
	}

	/** El menú se cierra con el editor abierto: se guarda y se recarga como al salir. */
	@Override
	public void closed() {
		saveIfDirty();
		reloadIfActive();
	}

	private void close() {
		if (!saveIfDirty()) return;
		reloadIfActive();
		if (textureId != null) Minecraft.getInstance().getTextureManager().release(textureId);
		textureId = null;
		texture = null;
		onClose.run();
	}

	private void status(String text) {
		status = text;
		statusUntil = System.currentTimeMillis() + 4000;
	}
}
