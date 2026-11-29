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
	private static final int PANEL_W = 166;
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

	// Vista del lienzo: zoom (1 = cabe entera) y el píxel de la textura que queda en el centro; y lo del último
	// fotograma, para el zoom con la rueda.
	private float zoom = 1.0F;
	private float viewX;
	private float viewY;
	private float fitCell = 1.0F;
	private int canvasX;
	private int canvasY;
	private int canvasW;
	private int canvasH;
	private float canvasOx;
	private float canvasOy;
	private float canvasCell;
	private float canvasGuiScale = 1.0F;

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
		int listW = Math.max(110, Math.min(160, w * 22 / 100));
		renderList(ui, x, top, listW, bodyH);
		int panelX = x + w - PANEL_W;
		renderPanel(ui, panelX, top, PANEL_W, bodyH);
		int middleX = x + listW + 10;
		renderCanvas(ui, middleX, top, panelX - 10 - middleX, bodyH);
	}

	private void renderBar(Ui ui, int x, int y, int w) {
		int left = button(ui, "< Packs", x, y, false, true, this::close) + 6;
		String title = "Texture editor · " + packName + " · " + resolution + "x";
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(title, w / 2), left, y + 3, ThemeManager.text(), false);
		int right = x + w;
		right = rightButton(ui, dirty ? "Save" : "Saved", right, y, dirty, editing != null && (dirty || needsReload), this::saveAndReload);
		right = rightButton(ui, "Revert", right - 3, y, false, editing != null, this::revert);
		rightButton(ui, "Folder", right - 3, y, false, true, () -> Util.getPlatform().openPath(pack));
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
			if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
				int sw = ui.font.width(status);
				ui.g.drawString(ui.font, status, x + (w - sw) / 2, y + h / 2 + 30, ThemeManager.accent(), false);
			}
			return;
		}
		int frameH = height / frames;
		int footer = 28;
		int areaH = Math.max(16, h - footer);
		float guiScale = (float) Minecraft.getInstance().getWindow().getGuiScale();
		// Tamaño de cada píxel de la textura: lo que hace que quepa entera (aunque sea menos de un píxel de la pantalla
		// en las texturas muy grandes) por el zoom, redondeado a píxeles enteros de la pantalla para que se vea nítido.
		fitCell = Math.min((float) w / width, (float) areaH / frameH);
		float cellReal = realCell(zoom, guiScale);
		float cell = cellReal / guiScale;
		float fullW = cell * width;
		float fullH = cell * frameH;
		// Si cabe, centrada; si no (con zoom), alrededor del punto que se está mirando.
		float ox;
		float oy;
		if (fullW <= w) {
			viewX = width / 2.0F;
			ox = x + (w - fullW) / 2.0F;
		} else {
			viewX = Math.max(w / 2.0F / cell, Math.min(width - w / 2.0F / cell, viewX));
			ox = x + w / 2.0F - viewX * cell;
		}
		if (fullH <= areaH) {
			viewY = frameH / 2.0F;
			oy = y + (areaH - fullH) / 2.0F;
		} else {
			viewY = Math.max(areaH / 2.0F / cell, Math.min(frameH - areaH / 2.0F / cell, viewY));
			oy = y + areaH / 2.0F - viewY * cell;
		}
		// Alineada con los píxeles de la pantalla.
		ox = Math.round(ox * guiScale) / guiScale;
		oy = Math.round(oy * guiScale) / guiScale;
		canvasX = x;
		canvasY = y;
		canvasW = w;
		canvasH = areaH;
		canvasOx = ox;
		canvasOy = oy;
		canvasCell = cell;
		canvasGuiScale = guiScale;

		int vx0 = Math.max(x, (int) Math.floor(ox));
		int vy0 = Math.max(y, (int) Math.floor(oy));
		int vx1 = Math.min(x + w, (int) Math.ceil(ox + fullW));
		int vy1 = Math.min(y + areaH, (int) Math.ceil(oy + fullH));
		ui.g.fill(vx0 - 2, vy0 - 2, vx1 + 2, vy1 + 2, ThemeManager.border());

		ui.pushClip(x, y, w, areaH);
		// Píxeles de la textura que se ven.
		int tx0 = Math.max(0, (int) Math.floor((vx0 - ox) / cell));
		int ty0 = Math.max(0, (int) Math.floor((vy0 - oy) / cell));
		int tx1 = Math.min(width, (int) Math.ceil((vx1 - ox) / cell) + 1);
		int ty1 = Math.min(frameH, (int) Math.ceil((vy1 - oy) / cell) + 1);
		ui.g.pose().pushMatrix();
		ui.g.pose().translate(ox, oy);
		ui.g.pose().scale(cell, cell);
		// Fondo de cuadros (de unos 8 px de la interfaz) para ver los píxeles transparentes.
		int square = Math.max(1, Math.round(8.0F / cell));
		for (int cy = ty0 / square * square; cy < ty1; cy += square) {
			for (int cx = tx0 / square * square; cx < tx1; cx += square) {
				boolean light = ((cx / square) + (cy / square)) % 2 == 0;
				ui.g.fill(cx, cy, Math.min(width, cx + square), Math.min(frameH, cy + square), light ? 0xFF4A4A52 : 0xFF3A3A40);
			}
		}
		ui.g.blit(RenderPipelines.GUI_TEXTURED, textureId, 0, 0, 0.0F, frame * frameH, width, frameH, width, frameH, width, height);
		ui.g.pose().popMatrix();

		// Rejilla y contorno del pincel en píxeles de la pantalla (líneas de 1 px).
		boolean over = ui.hovered(x, y, w, areaH) && ui.mouseX >= ox && ui.mouseY >= oy && ui.mouseX < ox + fullW && ui.mouseY < oy + fullH;
		hoverX = -1;
		hoverY = -1;
		if (over) {
			hoverX = Math.min(width - 1, (int) Math.floor((ui.mouseX - ox) / cell));
			hoverY = Math.min(frameH - 1, (int) Math.floor((ui.mouseY - oy) / cell));
		}
		if ((grid && cellReal >= 6.0F) || over) {
			float inv = 1.0F / guiScale;
			int rox = Math.round(ox * guiScale);
			int roy = Math.round(oy * guiScale);
			ui.g.pose().pushMatrix();
			ui.g.pose().scale(inv, inv);
			if (grid && cellReal >= 6.0F) {
				int line = 0x28FFFFFF;
				int top = Math.round(vy0 * guiScale);
				int bottom = Math.round(vy1 * guiScale);
				int left = Math.round(vx0 * guiScale);
				int right = Math.round(vx1 * guiScale);
				for (int gx = Math.max(1, tx0); gx < Math.min(width, tx1); gx++) {
					int lx = rox + Math.round(gx * cellReal);
					ui.g.fill(lx, top, lx + 1, bottom, line);
				}
				for (int gy = Math.max(1, ty0); gy < Math.min(frameH, ty1); gy++) {
					int ly = roy + Math.round(gy * cellReal);
					ui.g.fill(left, ly, right, ly + 1, line);
				}
			}
			if (over) {
				int size = tool == Tool.PENCIL || tool == Tool.ERASER ? brush : 1;
				int sx = hoverX - (size - 1) / 2;
				int sy = hoverY - (size - 1) / 2;
				int box = Math.max(2, Math.round(size * cellReal));
				ui.g.renderOutline(rox + Math.round(sx * cellReal), roy + Math.round(sy * cellReal), box, box, 0xFFFFFFFF);
				if (mirror) {
					int mx = width - 1 - hoverX - size / 2;
					ui.g.renderOutline(rox + Math.round(mx * cellReal), roy + Math.round(sy * cellReal), box, box, 0x88FFFFFF);
				}
			}
			ui.g.pose().popMatrix();
		}
		ui.popClip();

		// Rueda: zoom alrededor del ratón.
		ui.scroll(x, y, w, areaH, amount -> zoomAt(amount > 0 ? 2.0F : 0.5F, ui.mouseX, ui.mouseY));
		final float cOx = ox;
		final float cOy = oy;
		final float cCell = cell;
		ui.click(x, y, w, areaH, (mx, my, button) -> {
			if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
				// Rueda pulsada: mover la vista.
				float startX = viewX;
				float startY = viewY;
				ui.startDrag((ddx, ddy) -> {
					viewX = startX - (float) (ddx - mx) / cCell;
					viewY = startY - (float) (ddy - my) / cCell;
				}, mx, my);
				return true;
			}
			int px = (int) Math.floor((mx - cOx) / cCell);
			int py = (int) Math.floor((my - cOy) / cCell);
			if (px < 0 || py < 0 || px >= width || py >= frameH) return false;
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
				int qx = (int) Math.floor((ddx - cOx) / cCell);
				int qy = (int) Math.floor((ddy - cOy) / cCell);
				dab(qx, qy, paint);
			}, mx, my);
			strokeDone();
			return true;
		});

		// Debajo: tamaño y coordenadas, el fotograma si es animada y el zoom; y en la segunda línea, el aviso.
		int infoY = y + areaH + 4;
		String info = width + "x" + frameH + (hoverX >= 0 ? "  " + hoverX + ", " + hoverY : "");
		ui.g.drawString(ui.font, info, x, infoY + 2, ThemeManager.textMuted(), false);
		int right = x + w;
		right = smallButtonRight(ui, "+", right, infoY, () -> zoomAt(2.0F, x + w / 2, y + areaH / 2));
		right = smallButtonRight(ui, "Fit", right - 2, infoY, () -> zoom = 1.0F);
		right = smallButtonRight(ui, "-", right - 2, infoY, () -> zoom = Math.max(1.0F, zoom / 2.0F));
		String percent = Math.round(cellReal / Math.max(1.0E-4F, realCell(1.0F, guiScale)) * 100.0F) + "%";
		ui.g.drawString(ui.font, percent, right - 4 - ui.font.width(percent), infoY + 2, ThemeManager.textMuted(), false);
		if (frames > 1) {
			String label = "Frame " + (frame + 1) + "/" + frames;
			int lw = ui.font.width(label);
			int fx = x + (w - lw) / 2;
			ui.g.drawString(ui.font, label, fx, infoY + 15, ThemeManager.text(), false);
			smallButton(ui, "<", fx - 18, infoY + 13, () -> frame = (frame + frames - 1) % frames);
			smallButton(ui, ">", fx + lw + 6, infoY + 13, () -> frame = (frame + 1) % frames);
		}
		if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
			int maxW = frames > 1 ? w / 2 - 50 : w;
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(status, maxW), x, infoY + 15, ThemeManager.accent(), false);
		}
	}

	/** Píxeles de la pantalla por píxel de la textura con ese zoom (enteros salvo si la textura no cabe ni así). */
	private float realCell(float zoomLevel, float guiScale) {
		float real = fitCell * guiScale * zoomLevel;
		return real >= 1.0F ? (float) Math.floor(real) : real;
	}

	/** Cambia el zoom dejando quieto el píxel que hay debajo de (mouseX, mouseY). */
	private void zoomAt(float factor, double mouseX, double mouseY) {
		if (canvasCell <= 0.0F) return;
		float maxZoom = Math.max(1.0F, 96.0F / Math.max(1.0E-4F, fitCell * canvasGuiScale));
		float next = Math.max(1.0F, Math.min(maxZoom, zoom * factor));
		if (next == zoom) return;
		// Píxel de la textura bajo el ratón, que tiene que seguir ahí con el zoom nuevo.
		float tx = (float) (mouseX - canvasOx) / canvasCell;
		float ty = (float) (mouseY - canvasOy) / canvasCell;
		zoom = next;
		float cell = realCell(zoom, canvasGuiScale) / canvasGuiScale;
		viewX = tx + (canvasX + canvasW / 2.0F - (float) mouseX) / cell;
		viewY = ty + (canvasY + canvasH / 2.0F - (float) mouseY) / cell;
	}

	/** Acerca la vista {@code times} veces (x2 cada vez) hacia el centro (para las pruebas). */
	public void zoomIn(int times) {
		for (int i = 0; i < times; i++) zoomAt(2.0F, canvasX + canvasW / 2.0, canvasY + canvasH / 2.0);
	}

	private void pan(float dx, float dy) {
		if (canvasCell <= 0.0F) return;
		viewX += dx * canvasW / canvasCell / 4.0F;
		viewY += dy * canvasH / canvasCell / 4.0F;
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
		cursor += ColorPicker.HEIGHT + 6;

		// Colores de la textura (los más usados) y los últimos que has usado.
		cursor = swatches(ui, "In this texture", palette, x, cursor, w);
		cursor = swatches(ui, "Recent", recent, x, cursor, w);

		// Vista previa a tamaño real y al doble.
		if (editing != null && cursor + 20 < y + h) {
			int frameH = height / frames;
			int big = Math.min(w, Math.min(64, y + h - cursor - 14));
			ui.g.drawString(ui.font, "Preview", x, cursor, ThemeManager.textMuted(), false);
			cursor += 10;
			// A tamaño real (como en el juego, con el tamaño de la de Minecraft) y en grande, sin pasarse de su sitio.
			float real = 16.0F / Math.max(16, resolution);
			int realW = Math.max(1, Math.round(width * real));
			int realH = Math.max(1, Math.round(frameH * real));
			if (Math.max(realW, realH) > 20) {
				float shrink = 20.0F / Math.max(realW, realH);
				realW = Math.max(1, Math.round(realW * shrink));
				realH = Math.max(1, Math.round(realH * shrink));
			}
			ui.g.blit(RenderPipelines.GUI_TEXTURED, textureId, x, cursor, 0.0F, frame * frameH, realW, realH, width, frameH, width, height);
			int bigW = width >= frameH ? big : Math.max(1, big * width / frameH);
			int bigH = width >= frameH ? Math.max(1, big * frameH / width) : big;
			ui.g.blit(RenderPipelines.GUI_TEXTURED, textureId, x + 24, cursor, 0.0F, frame * frameH, bigW, bigH, width, frameH, width, height);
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

	/** Como smallButton pero alineado a la derecha en {@code right}; devuelve su borde izquierdo. */
	private static int smallButtonRight(Ui ui, String label, int right, int y, Runnable action) {
		int left = right - ui.font.width(label) - 8;
		smallButton(ui, label, left, y, action);
		return left;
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
		// Zoom con + / - (y 0 para que quepa entera) y mover la vista con las flechas.
		if (key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD) {
			zoomAt(2.0F, canvasX + canvasW / 2.0, canvasY + canvasH / 2.0);
			return true;
		}
		if (key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT) {
			zoomAt(0.5F, canvasX + canvasW / 2.0, canvasY + canvasH / 2.0);
			return true;
		}
		if (key == GLFW.GLFW_KEY_0 || key == GLFW.GLFW_KEY_KP_0) {
			zoom = 1.0F;
			return true;
		}
		switch (key) {
			case GLFW.GLFW_KEY_LEFT -> {
				pan(-1, 0);
				return true;
			}
			case GLFW.GLFW_KEY_RIGHT -> {
				pan(1, 0);
				return true;
			}
			case GLFW.GLFW_KEY_UP -> {
				pan(0, -1);
				return true;
			}
			case GLFW.GLFW_KEY_DOWN -> {
				pan(0, 1);
				return true;
			}
			default -> {
			}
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
			zoom = 1.0F;
			viewX = width / 2.0F;
			viewY = height / frames / 2.0F;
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
