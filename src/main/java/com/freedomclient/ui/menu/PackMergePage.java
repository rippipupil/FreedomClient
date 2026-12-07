package com.freedomclient.ui.menu;

import com.freedomclient.FreedomClient;
import com.freedomclient.pack.PackFiles;
import com.freedomclient.pack.PackMerge;
import com.freedomclient.ui.Draw;
import com.freedomclient.ui.ScrollArea;
import com.freedomclient.ui.TextField;
import com.freedomclient.ui.Ui;
import com.freedomclient.ui.theme.ThemeManager;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.resources.IoSupplier;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Merge (pestaña Packs → Merge): juntas dos o más paquetes en uno nuevo. Primero eliges los paquetes y su orden; luego,
 * en una cuadrícula por categorías (objetos, bloques, armaduras y mobs, partículas, interfaz, sonidos), cada cosa enseña
 * la versión que se va a usar y, al hacer clic, una ventana con la de cada paquete que la tiene y la de Minecraft
 * (Vanilla) para elegir. Lo que no elijas sale del paquete de más arriba que lo tenga. Al terminar se crea el paquete
 * (con su nombre y su icono) y se pone; si luego cambias algo, se puede reescribir. Lo elegido se guarda solo
 * (config/freedomclient-merge.json), así que al volver sigue como lo dejaste.
 */
public class PackMergePage implements MenuPage {
	private static final int BAR = 14;
	private static final int PANEL_W = 170;
	private static final int CELL = 24;
	private static final int MAX_PACKS = 8;
	private static final int THUMB_CACHE = 400;
	/** Lo que se elige en vez de un paquete: la textura de Minecraft (no se copia nada). */
	public static final String VANILLA = "vanilla";
	private static final Path SESSION = FabricLoader.getInstance().getConfigDir().resolve("freedomclient-merge.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** Color de cada paquete (en la cuadrícula, una raya abajo dice de cuál sale cada cosa). */
	private static final int[] COLORS = {0xFF5AB4FF, 0xFFFF8C42, 0xFF4CC38A, 0xFFE86A92, 0xFFF2C94C, 0xFF9B6BFF, 0xFF3FD7FF, 0xFFD7263D};
	private static final int VANILLA_COLOR = 0xFF8A8A92;

	private enum Step { PICK, BROWSE }

	private final Runnable onClose;
	private Step step = Step.PICK;

	// Lo que se guarda entre sesiones.
	private final List<String> packIds = new ArrayList<>();
	/** Lo elegido a mano: cada cosa y el id del paquete del que sale (o VANILLA). */
	private final Map<Identifier, String> picks = new HashMap<>();
	private final TextField name = new TextField(48);
	private String iconPack;
	private Identifier iconTexture;
	private Path output;
	private boolean dirty = true;

	// Abierto mientras se elige.
	private final List<PackResources> resources = new ArrayList<>();
	private final List<String> titles = new ArrayList<>();
	private PackResources vanilla;
	private final List<Identifier> entries = new ArrayList<>();
	/** En qué paquetes está cada cosa (un bit por paquete, en el orden de la lista). */
	private final Map<Identifier, Integer> presence = new HashMap<>();

	private int category;
	private final TextField search = new TextField(32);
	private boolean onlyDifferences;
	private final ScrollArea scroll = new ScrollArea();
	private final ScrollArea packScroll = new ScrollArea();
	/** Cosa con la ventana de elegir abierta, o null. */
	private Identifier window;

	// Escribiendo el paquete (en otro hilo, para no congelar el juego).
	private volatile boolean merging;
	private volatile boolean closeWhenDone;
	private final AtomicInteger mergeDone = new AtomicInteger();
	private int mergeTotal;

	private String status = "";
	private long statusUntil;

	private final Map<String, PackFusionPage.Thumb> thumbs = new LinkedHashMap<>(64, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, PackFusionPage.Thumb> eldest) {
			if (size() <= THUMB_CACHE) return false;
			if (eldest.getValue() != null) Minecraft.getInstance().getTextureManager().release(eldest.getValue().texture());
			return true;
		}
	};
	private int thumbSerial;

	public PackMergePage(Runnable onClose) {
		this.onClose = onClose;
		name.setText("Merged Pack");
		loadSession();
	}

	private static PackRepository repository() {
		return Minecraft.getInstance().getResourcePackRepository();
	}

	// ------------------------------------------------------------------ dibujo

	@Override
	public void render(Ui ui, int x, int y, int w, int h) {
		boolean blocked = window != null || merging;
		int mouseX = ui.mouseX;
		int mouseY = ui.mouseY;
		// Con una ventana encima, lo de detrás no se ilumina al pasar el ratón.
		if (blocked) {
			ui.mouseX = -10000;
			ui.mouseY = -10000;
		}
		if (step == Step.PICK) renderPick(ui, x, y, w, h);
		else renderBrowse(ui, x, y, w, h);
		ui.mouseX = mouseX;
		ui.mouseY = mouseY;
		if (merging) renderMerging(ui, x, y, w, h);
		else if (window != null) renderWindow(ui, x, y, w, h);
	}

	// ------------------------------------------------------------------ paso 1: los paquetes

	private void renderPick(Ui ui, int x, int y, int w, int h) {
		int left = PackFusionPage.button(ui, "< Packs", x, y, false, true, this::close) + 8;
		String title = "Merge · Pick 2 or more packs to join into a new one";
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(title, w - (left - x) - 70), left, y + 3, ThemeManager.text(), false);
		PackFusionPage.rightButton(ui, "Next >", x + w, y, true, packIds.size() >= 2, this::openBrowse);

		int listY = y + BAR + 8;
		int listH = h - BAR - 8;
		int colW = (w - 10) * 56 / 100;
		List<Pack> packs = choosable();
		int cardH = 26;
		int offset = packScroll.begin(ui, x, listY, colW, listH);
		for (int i = 0; i < packs.size(); i++) {
			Pack pack = packs.get(i);
			int cy = listY + i * (cardH + 3) - offset;
			if (cy + cardH < listY || cy > listY + listH) continue;
			int index = packIds.indexOf(pack.getId());
			boolean in = index >= 0;
			boolean hovered = ui.hovered(x, cy, colW, cardH) && ui.hovered(x, listY, colW, listH);
			int fill = in ? ThemeManager.mix(ThemeManager.card(), ThemeManager.accent(), 0.22F) : hovered ? ThemeManager.cardHover() : ThemeManager.card();
			Draw.bevelPanel(ui.g, x, cy, colW, cardH, fill, in ? ThemeManager.accent() : hovered ? ThemeManager.highlight()
					: ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.4F));
			if (in) ui.g.fill(x + 2, cy + 2, x + 5, cy + cardH - 2, color(index));
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(pack.getTitle().getString(), colW - 70), x + 9, cy + 4, ThemeManager.text(), false);
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(pack.getDescription().getString().replace('\n', ' '), colW - 70), x + 9, cy + 14,
					ThemeManager.textMuted(), false);
			String tag = in ? "#" + (index + 1) : "+ Add";
			ui.g.drawString(ui.font, tag, x + colW - 8 - ui.font.width(tag), cy + 9, in ? color(index) : ThemeManager.accent(), false);
			int top = Math.max(cy, listY);
			int bottom = Math.min(cy + cardH, listY + listH);
			if (bottom > top) {
				ui.click(x, top, colW, bottom - top, (mx, my, b) -> {
					togglePack(pack.getId());
					ui.playClick();
					return true;
				});
			}
		}
		if (packs.isEmpty()) ui.g.drawString(ui.font, "There are no texture packs to merge.", x + 4, listY + 4, ThemeManager.textMuted(), false);
		packScroll.end(ui, x, listY, colW, listH, packs.size() * (cardH + 3));

		// El orden: el de arriba es el que se usa en lo que no elijas.
		int ox = x + colW + 10;
		int ow = w - colW - 10;
		Draw.panel(ui.g, ox, listY, ow, listH, ThemeManager.shade(), ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.5F));
		int cursor = listY + 6;
		ui.g.drawString(ui.font, "Merge order", ox + 6, cursor, ThemeManager.accent(), false);
		cursor += 12;
		for (String line : PackFusionPage.wrap(ui, "Top first: what you don't pick comes from the highest pack that has it.", ow - 12)) {
			ui.g.drawString(ui.font, line, ox + 6, cursor, ThemeManager.textMuted(), false);
			cursor += 10;
		}
		cursor += 4;
		for (int i = 0; i < packIds.size(); i++) {
			int index = i;
			String id = packIds.get(i);
			Pack pack = repository().getPack(id);
			String label = (i + 1) + ". " + (pack != null ? pack.getTitle().getString() : id);
			ui.g.fill(ox + 6, cursor + 1, ox + 10, cursor + 13, color(i));
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(label, ow - 70), ox + 14, cursor + 3, ThemeManager.text(), false);
			int bx = ox + ow - 6 - 3 * 15;
			PackFusionPage.chip(ui, "↑", bx, cursor, 13, false, () -> move(index, -1));
			PackFusionPage.chip(ui, "↓", bx + 15, cursor, 13, false, () -> move(index, 1));
			PackFusionPage.chip(ui, "×", bx + 30, cursor, 13, false, () -> togglePack(id));
			cursor += 17;
		}
		if (packIds.isEmpty()) {
			ui.g.drawString(ui.font, "Click packs on the left to add them.", ox + 6, cursor, ThemeManager.textMuted(), false);
			cursor += 12;
		} else if (packIds.size() < 2) {
			ui.g.drawString(ui.font, "Add at least one more.", ox + 6, cursor, ThemeManager.textMuted(), false);
			cursor += 12;
		}
		if (output != null) {
			cursor += 6;
			for (String line : PackFusionPage.wrap(ui, "Last merge: " + output.getFileName() + " (you can rewrite it).", ow - 12)) {
				ui.g.drawString(ui.font, line, ox + 6, cursor, ThemeManager.textMuted(), false);
				cursor += 10;
			}
		}
		renderStatus(ui, ox + 6, Math.max(cursor + 8, listY + listH - 30), ow - 12);
	}

	/** Paquetes que se pueden juntar: los tuyos y los que trae el juego, menos Minecraft (es la opción Vanilla) y el resultado. */
	private List<Pack> choosable() {
		List<Pack> packs = new ArrayList<>();
		String result = output != null ? PackFiles.packId(output) : null;
		for (Pack pack : repository().getAvailablePacks()) {
			String id = pack.getId();
			if (com.freedomclient.pack.FreedomPack.isInternal(id) || id.equals(com.freedomclient.pack.FreedomPack.ID)) continue;
			if (id.equals(VANILLA) || id.equals(result) || pack.isRequired() || pack.isFixedPosition()) continue;
			packs.add(pack);
		}
		packs.sort(java.util.Comparator.comparingInt(PackFusionPage::group)
				.thenComparing(pack -> pack.getTitle().getString(), String.CASE_INSENSITIVE_ORDER));
		return packs;
	}

	private void togglePack(String id) {
		if (!packIds.remove(id)) {
			if (packIds.size() >= MAX_PACKS) {
				status("Up to " + MAX_PACKS + " packs at once.");
				return;
			}
			packIds.add(id);
			if (iconPack == null) iconPack = id;
		} else if (id.equals(iconPack)) {
			iconPack = packIds.isEmpty() ? null : packIds.get(0);
			iconTexture = null;
		}
		dirty = true;
		saveSession();
	}

	private void move(int index, int by) {
		int to = index + by;
		if (to < 0 || to >= packIds.size()) return;
		packIds.add(to, packIds.remove(index));
		dirty = true;
		saveSession();
	}

	private static int color(int index) {
		return COLORS[Math.floorMod(index, COLORS.length)];
	}

	// ------------------------------------------------------------------ paso 2: elegir

	/** Abre los paquetes y apunta qué tiene cada uno. */
	private void openBrowse() {
		closeResources();
		packIds.removeIf(id -> repository().getPack(id) == null);
		if (packIds.size() < 2) {
			status("Pick at least 2 packs.");
			return;
		}
		Map<Identifier, Integer> found = new HashMap<>();
		for (int i = 0; i < packIds.size(); i++) {
			Pack pack = repository().getPack(packIds.get(i));
			PackResources opened;
			try {
				opened = pack.open();
			} catch (Exception e) {
				FreedomClient.LOGGER.warn("Merge: could not open the pack {}", pack.getId(), e);
				status("Could not open " + pack.getTitle().getString());
				closeResources();
				return;
			}
			resources.add(opened);
			titles.add(pack.getTitle().getString());
			int bit = 1 << i;
			for (String namespace : opened.getNamespaces(PackType.CLIENT_RESOURCES)) {
				for (String folder : new String[] {"textures", "sounds"}) {
					opened.listResources(PackType.CLIENT_RESOURCES, namespace, folder, (id, supplier) -> {
						String path = id.getPath();
						if (path.endsWith(".png") || path.endsWith(".ogg")) found.merge(id, bit, (a, b) -> a | b);
					});
				}
			}
		}
		Pack minecraft = repository().getPack(VANILLA);
		if (minecraft != null) {
			try {
				vanilla = minecraft.open();
			} catch (Exception e) {
				FreedomClient.LOGGER.warn("Merge: could not open the Minecraft pack", e);
			}
		}
		presence.clear();
		presence.putAll(found);
		entries.clear();
		entries.addAll(found.keySet());
		entries.sort((a, b) -> {
			boolean va = a.getNamespace().equals("minecraft");
			boolean vb = b.getNamespace().equals("minecraft");
			if (va != vb) return va ? -1 : 1;
			return a.getPath().compareTo(b.getPath());
		});
		window = null;
		scroll.reset();
		step = Step.BROWSE;
	}

	private void backToPick() {
		saveSession();
		closeResources();
		window = null;
		step = Step.PICK;
	}

	/** De qué paquete sale una cosa: el elegido a mano si lo tiene (o Vanilla) y si no, el de más arriba que la tenga. */
	private String sourceOf(Identifier id) {
		String pick = picks.get(id);
		if (pick != null && (pick.equals(VANILLA) || has(id, packIds.indexOf(pick)))) return pick;
		int mask = presence.getOrDefault(id, 0);
		for (int i = 0; i < packIds.size(); i++) {
			if ((mask & (1 << i)) != 0) return packIds.get(i);
		}
		return VANILLA;
	}

	private boolean has(Identifier id, int index) {
		return index >= 0 && (presence.getOrDefault(id, 0) & (1 << index)) != 0;
	}

	private boolean picked(Identifier id) {
		String pick = picks.get(id);
		return pick != null && (pick.equals(VANILLA) || has(id, packIds.indexOf(pick)));
	}

	private int colorOf(String source) {
		return source.equals(VANILLA) ? VANILLA_COLOR : color(packIds.indexOf(source));
	}

	private String titleOf(String source) {
		int index = packIds.indexOf(source);
		return source.equals(VANILLA) ? "Vanilla" : index >= 0 && index < titles.size() ? titles.get(index) : source;
	}

	private List<Identifier> filtered() {
		String query = search.getText().toLowerCase(Locale.ROOT).trim();
		List<Identifier> list = new ArrayList<>();
		for (Identifier id : entries) {
			if (PackFusionPage.categoryOf(id) != category) continue;
			if (onlyDifferences && Integer.bitCount(presence.getOrDefault(id, 0)) < 2) continue;
			if (!query.isEmpty() && !PackFusionPage.displayName(id).toLowerCase(Locale.ROOT).contains(query)) continue;
			list.add(id);
		}
		return list;
	}

	private void renderBrowse(Ui ui, int x, int y, int w, int h) {
		int left = PackFusionPage.button(ui, "< Back", x, y, false, true, this::backToPick) + 8;
		// Botones de la derecha: escribir el paquete (o reescribir el de la última vez) y guardarlo como otro.
		String main = output != null ? (dirty ? "Rewrite" : "Rewrite (up to date)") : "Merge";
		int mainW = ui.font.width(main) + 12;
		PackFusionPage.rightButton(ui, main, x + w, y, true, true, () -> startMerge(output));
		int right = x + w - mainW;
		if (output != null) {
			String other = "Save as new";
			int otherW = ui.font.width(other) + 12;
			PackFusionPage.rightButton(ui, other, right - 3, y, false, true, () -> startMerge(null));
			right -= otherW + 3;
		}
		String title = "Merge · " + String.join(" + ", titles);
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(title, right - left - 6), left, y + 3, ThemeManager.text(), false);

		int top = y + BAR + 6;
		int gridW = w - PANEL_W - 10;
		// Fila 1: categorías (pueden pasar por encima de la columna de la derecha, que empieza más abajo).
		int cx = x;
		for (int i = 0; i < PackFusionPage.CATEGORIES.length; i++) {
			String label = PackFusionPage.CATEGORIES[i][0];
			int cw = ui.font.width(label) + 10;
			int index = i;
			PackFusionPage.chip(ui, label, cx, top, cw, category == i, () -> {
				category = index;
				scroll.reset();
			});
			cx += cw + 3;
		}

		// Fila 2: buscador y el filtro de "solo donde hay que elegir".
		int row = top + 16;
		int searchW = Math.min(120, gridW / 3);
		search.render(ui, x, row, searchW, 13, "Search...");
		String diff = "Only differences";
		int dw = ui.font.width(diff) + 10;
		PackFusionPage.chip(ui, diff, x + searchW + 6, row, dw, onlyDifferences, () -> {
			onlyDifferences = !onlyDifferences;
			scroll.reset();
		});
		List<Identifier> shown = filtered();
		String count = shown.size() + " shown";
		ui.g.drawString(ui.font, count, x + gridW - ui.font.width(count), row + 3, ThemeManager.textMuted(), false);

		// Fila 3: "todo de un paquete" (en lo que se ve ahora), de Vanilla, o volver a automático.
		row += 16;
		int ax = x;
		ui.g.drawString(ui.font, "All from:", ax, row + 3, ThemeManager.textMuted(), false);
		ax += ui.font.width("All from:") + 4;
		int chips = packIds.size() + 2;
		int chipMax = Math.max(40, (x + gridW - ax) / chips - 3);
		for (int i = 0; i < chips; i++) {
			String source = i < packIds.size() ? packIds.get(i) : i == packIds.size() ? VANILLA : null;
			String label = source == null ? "Auto" : source.equals(VANILLA) ? "Vanilla" : titleOf(source);
			int cw = Math.min(ui.font.width(label) + 14, chipMax);
			if (ax + cw > x + gridW) break;
			PackFusionPage.chip(ui, label, ax, row, cw, false, () -> takeAll(shown, source));
			if (source != null) ui.g.fill(ax + 2, row + 3, ax + 5, row + 10, colorOf(source));
			ax += cw + 3;
		}

		int gridY = row + 17;
		int gridH = y + h - gridY;
		Draw.panel(ui.g, x - 1, gridY - 1, gridW + 2, gridH + 2, ThemeManager.shade(), ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.5F));
		int columns = Math.max(1, (gridW - 4) / (CELL + 2));
		int rows = (shown.size() + columns - 1) / columns;
		int offset = scroll.begin(ui, x, gridY, gridW, gridH);
		int firstRow = Math.max(0, offset / (CELL + 2));
		int lastRow = Math.min(rows, (offset + gridH) / (CELL + 2) + 1);
		for (int r = firstRow; r < lastRow; r++) {
			for (int c = 0; c < columns; c++) {
				int i = r * columns + c;
				if (i >= shown.size()) break;
				renderCell(ui, shown.get(i), x + 3 + c * (CELL + 2), gridY + 3 + r * (CELL + 2) - offset, gridY, gridH);
			}
		}
		if (shown.isEmpty()) ui.g.drawString(ui.font, onlyDifferences ? "No differences here." : "Nothing here.", x + 4, gridY + 4, ThemeManager.textMuted(), false);
		scroll.end(ui, x, gridY, gridW, gridH, rows * (CELL + 2) + 6);

		renderSide(ui, x + w - PANEL_W, top + 16, PANEL_W, y + h - top - 16);
	}

	private void renderCell(Ui ui, Identifier id, int x, int y, int clipY, int clipH) {
		if (y + CELL < clipY || y > clipY + clipH) return;
		String source = sourceOf(id);
		boolean hovered = ui.hovered(x, y, CELL, CELL) && ui.hovered(x, clipY, CELL + 4, clipH);
		ui.g.fill(x, y, x + CELL, y + CELL, hovered ? ThemeManager.cardHover() : ThemeManager.card());
		if (id.getPath().endsWith(".ogg")) {
			ui.g.drawString(ui.font, "♪", x + (CELL - ui.font.width("♪")) / 2, y + 7, ThemeManager.accent(), false);
		} else {
			PackFusionPage.Thumb thumb = thumbFor(source, id);
			if (thumb != null) PackFusionPage.drawThumb(ui, thumb, x + 3, y + 2, CELL - 6);
			else PackFusionPage.emptySlot(ui, x + 3, y + 2, CELL - 6);
		}
		// Raya del color del paquete del que sale; con marco si se ha elegido a mano.
		ui.g.fill(x, y + CELL - 2, x + CELL, y + CELL, colorOf(source));
		if (picked(id)) ui.g.renderOutline(x, y, CELL, CELL, ThemeManager.accent());
		if (hovered) {
			int versions = Integer.bitCount(presence.getOrDefault(id, 0));
			ui.tooltip(PackFusionPage.displayName(id) + " · " + titleOf(source) + (picked(id) ? "" : " (auto)")
					+ (versions > 1 ? " · in " + versions + " packs" : ""));
		}
		int top = Math.max(y, clipY);
		int bottom = Math.min(y + CELL, clipY + clipH);
		if (bottom > top) {
			ui.click(x, top, CELL, bottom - top, (mx, my, b) -> {
				window = id;
				ui.playClick();
				return true;
			});
		}
	}

	/** Panel de la derecha: nombre e icono del paquete nuevo, de dónde sale cada cosa y avisos. */
	private void renderSide(Ui ui, int x, int y, int w, int h) {
		int cursor = y;
		ui.g.drawString(ui.font, "New pack", x, cursor, ThemeManager.accent(), false);
		cursor += 11;
		String before = name.getText();
		name.render(ui, x, cursor, w, 13, "Pack name");
		if (!name.getText().equals(before)) {
			dirty = true;
			saveSession();
		}
		cursor += 18;
		// Icono: el de uno de los paquetes o una textura (desde la ventana de cada cosa).
		int size = 40;
		ui.g.fill(x, cursor, x + size, cursor + size, 0xFF3A3A40);
		PackFusionPage.Thumb icon = iconThumb();
		if (icon != null) PackFusionPage.drawThumb(ui, icon, x, cursor, size);
		else ui.g.drawString(ui.font, "?", x + (size - ui.font.width("?")) / 2, cursor + size / 2 - 4, ThemeManager.textMuted(), false);
		ui.g.drawString(ui.font, "Icon", x + size + 6, cursor + 2, ThemeManager.textMuted(), false);
		String from = iconTexture != null ? PackFusionPage.displayName(iconTexture) : iconPack != null ? titleOf(iconPack) : "None";
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(from, w - size - 6), x + size + 6, cursor + 12, ThemeManager.text(), false);
		PackFusionPage.chip(ui, "<", x + size + 6, cursor + 25, 14, false, () -> cycleIcon(-1));
		PackFusionPage.chip(ui, ">", x + size + 23, cursor + 25, 14, false, () -> cycleIcon(1));
		cursor += size + 6;
		for (String line : PackFusionPage.wrap(ui, "Or open any texture and use \"Use as icon\".", w)) {
			ui.g.drawString(ui.font, line, x, cursor, ThemeManager.textMuted(), false);
			cursor += 10;
		}
		cursor += 6;

		// De dónde sale cada cosa (todas las categorías).
		ui.g.drawString(ui.font, "Taken from", x, cursor, ThemeManager.accent(), false);
		cursor += 12;
		Map<String, Integer> counts = new HashMap<>();
		for (Identifier id : entries) counts.merge(sourceOf(id), 1, Integer::sum);
		for (int i = 0; i <= packIds.size(); i++) {
			String source = i < packIds.size() ? packIds.get(i) : VANILLA;
			ui.g.fill(x, cursor + 1, x + 4, cursor + 9, colorOf(source));
			String count = String.valueOf(counts.getOrDefault(source, 0));
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(titleOf(source), w - 40), x + 8, cursor + 1, ThemeManager.text(), false);
			ui.g.drawString(ui.font, count, x + w - ui.font.width(count), cursor + 1, ThemeManager.textMuted(), false);
			cursor += 11;
		}
		cursor += 4;
		for (String line : PackFusionPage.wrap(ui, "Framed = picked by you; the rest comes from the highest pack that has it.", w)) {
			ui.g.drawString(ui.font, line, x, cursor, ThemeManager.textMuted(), false);
			cursor += 10;
		}
		renderStatus(ui, x, cursor + 6, w);
	}

	private void renderStatus(Ui ui, int x, int y, int w) {
		if (status.isEmpty() || System.currentTimeMillis() >= statusUntil) return;
		int cursor = y;
		for (String line : PackFusionPage.wrap(ui, status, w)) {
			ui.g.drawString(ui.font, line, x, cursor, ThemeManager.accent(), false);
			cursor += 10;
		}
	}

	/** "Todo de un paquete": lo que se ve ahora sale de ese paquete (lo que lo tenga), de Vanilla, o vuelve a automático (null). */
	private void takeAll(List<Identifier> shown, String source) {
		int index = source == null ? -1 : packIds.indexOf(source);
		int changed = 0;
		for (Identifier id : shown) {
			if (source == null) {
				if (picks.remove(id) != null) changed++;
			} else if (source.equals(VANILLA) || has(id, index)) {
				picks.put(id, source);
				changed++;
			}
		}
		dirty = true;
		saveSession();
		status(source == null ? "Back to automatic (" + changed + ")." : changed + " things from " + titleOf(source) + ".");
	}

	private void cycleIcon(int by) {
		if (packIds.isEmpty()) return;
		int index = iconTexture != null ? -1 : packIds.indexOf(iconPack);
		iconPack = packIds.get(Math.floorMod(index + by, packIds.size()));
		iconTexture = null;
		dirty = true;
		saveSession();
	}

	// ------------------------------------------------------------------ ventana de elegir

	private void renderWindow(Ui ui, int x, int y, int w, int h) {
		Identifier id = window;
		boolean sound = id.getPath().endsWith(".ogg");
		List<String> options = new ArrayList<>();
		options.add(VANILLA);
		for (int i = 0; i < packIds.size(); i++) {
			if (has(id, i)) options.add(packIds.get(i));
		}
		int big = Math.max(32, Math.min(72, (w - 60) / Math.max(1, options.size()) - 14));
		int boxW = big + 10;
		int ww = Math.max(250, options.size() * (boxW + 6) + 24);
		int wh = 34 + big + 30 + 34;
		int wx = x + (w - ww) / 2;
		int wy = y + (h - wh) / 2;

		ui.g.fill(x, y, x + w, y + h, 0xA0000000);
		// Clic fuera de la ventana: se cierra. Dentro, solo lo de la ventana.
		ui.click(x, y, w, h, (mx, my, b) -> {
			if (mx < wx || my < wy || mx >= wx + ww || my >= wy + wh) window = null;
			return true;
		});
		ui.scroll(x, y, w, h, amount -> {
		});
		Draw.bevelPanel(ui.g, wx, wy, ww, wh, ThemeManager.card(), ThemeManager.accent());
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(PackFusionPage.displayName(id), ww - 30), wx + 10, wy + 8, ThemeManager.text(), false);
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(id.getNamespace() + ":" + id.getPath(), ww - 20), wx + 10, wy + 19, ThemeManager.textMuted(), false);
		PackFusionPage.rightButton(ui, "×", wx + ww - 6, wy + 5, false, true, () -> window = null);

		String current = sourceOf(id);
		boolean manual = picked(id);
		int ox = wx + (ww - options.size() * (boxW + 6) + 6) / 2;
		int oy = wy + 34;
		for (String option : options) {
			boolean on = option.equals(current);
			boolean hovered = ui.hovered(ox, oy, boxW, big + 30);
			Draw.panel(ui.g, ox, oy, boxW, big + 30, hovered ? ThemeManager.cardHover() : ThemeManager.shade(),
					on ? ThemeManager.accent() : ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.4F));
			if (on) ui.g.renderOutline(ox + 1, oy + 1, boxW - 2, big + 28, ThemeManager.accent());
			int ix = ox + 5;
			int iy = oy + 5;
			ui.g.fill(ix, iy, ix + big, iy + big, 0xFF3A3A40);
			PackFusionPage.Thumb thumb = sound ? null : thumbFor(option, id);
			if (sound) {
				String note = option.equals(VANILLA) ? "Minecraft's" : "♪";
				ui.g.drawString(ui.font, note, ix + (big - ui.font.width(note)) / 2, iy + big / 2 - 4, ThemeManager.accent(), false);
			} else if (thumb != null) {
				PackFusionPage.drawThumb(ui, thumb, ix, iy, big);
			} else {
				for (String line : PackFusionPage.wrap(ui, option.equals(VANILLA) ? "Not in Minecraft" : "Missing", big - 4)) {
					ui.g.drawString(ui.font, line, ix + 2, iy + big / 2 - 4, ThemeManager.textMuted(), false);
					iy += 10;
				}
			}
			ui.g.fill(ox + 1, oy + big + 9, ox + boxW - 1, oy + big + 11, colorOf(option));
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(titleOf(option), boxW - 6), ox + 4, oy + big + 13, ThemeManager.text(), false);
			String info = thumb != null ? thumb.width() + "x" + thumb.height() : "";
			if (on) info = manual ? "picked" : "auto";
			ui.g.drawString(ui.font, info, ox + 4, oy + big + 22, on ? ThemeManager.accent() : ThemeManager.textMuted(), false);
			String chosen = option;
			ui.click(ox, oy, boxW, big + 30, (mx, my, b) -> {
				pick(id, chosen);
				window = null;
				ui.playClick();
				return true;
			});
			ox += boxW + 6;
		}

		int by = wy + wh - 20;
		int bx = wx + 10;
		if (!sound && !current.equals(VANILLA)) {
			bx = PackFusionPage.button(ui, "Use as icon", bx, by, false, true, () -> {
				iconPack = current;
				iconTexture = id;
				dirty = true;
				saveSession();
				status("Icon: " + PackFusionPage.displayName(id) + " from " + titleOf(current) + ".");
			}) + 4;
		}
		if (manual) {
			PackFusionPage.button(ui, "Back to auto", bx, by, false, true, () -> {
				picks.remove(id);
				dirty = true;
				saveSession();
				window = null;
			});
		}
		String hint = "Click the one you want";
		ui.g.drawString(ui.font, hint, wx + ww - 10 - ui.font.width(hint), by + 3, ThemeManager.textMuted(), false);
	}

	private void pick(Identifier id, String source) {
		picks.put(id, source);
		dirty = true;
		saveSession();
	}

	// ------------------------------------------------------------------ escribir el paquete

	private void renderMerging(Ui ui, int x, int y, int w, int h) {
		ui.g.fill(x, y, x + w, y + h, 0xA0000000);
		ui.click(x, y, w, h, (mx, my, b) -> true);
		int ww = 220;
		int wh = 44;
		int wx = x + (w - ww) / 2;
		int wy = y + (h - wh) / 2;
		Draw.bevelPanel(ui.g, wx, wy, ww, wh, ThemeManager.card(), ThemeManager.accent());
		ui.g.drawString(ui.font, "Merging " + name.getText().trim() + "...", wx + 10, wy + 8, ThemeManager.text(), false);
		int done = Math.min(mergeDone.get(), Math.max(1, mergeTotal));
		int barW = ww - 20;
		ui.g.fill(wx + 10, wy + 24, wx + 10 + barW, wy + 32, ThemeManager.shade());
		ui.g.fill(wx + 10, wy + 24, wx + 10 + barW * done / Math.max(1, mergeTotal), wy + 32, ThemeManager.accent());
		String count = done + " / " + mergeTotal;
		ui.g.drawString(ui.font, count, wx + ww - 10 - ui.font.width(count), wy + 8, ThemeManager.textMuted(), false);
	}

	/** Escribe el paquete (en {@code into} si es reescribir, o en uno nuevo) en otro hilo; al acabar lo pone. */
	private void startMerge(Path into) {
		if (merging || resources.isEmpty()) return;
		String packName = name.getText().trim();
		if (packName.isEmpty()) {
			status("Give the pack a name first.");
			return;
		}
		Map<Identifier, Integer> chosen = new LinkedHashMap<>();
		for (Identifier id : entries) {
			String source = sourceOf(id);
			if (!source.equals(VANILLA)) chosen.put(id, packIds.indexOf(source));
		}
		Map<Identifier, Integer> files = PackMerge.plan(resources, chosen);
		int iconIndex = iconPack != null ? packIds.indexOf(iconPack) : -1;
		PackMerge.Icon icon = new PackMerge.Icon(iconIndex >= 0 ? iconIndex : null, iconIndex >= 0 ? iconTexture : null);
		List<PackResources> packs = List.copyOf(resources);
		List<String> names = List.copyOf(titles);
		mergeDone.set(0);
		mergeTotal = files.size();
		merging = true;
		Thread thread = new Thread(() -> {
			Path folder = null;
			Exception failure = null;
			try {
				folder = PackMerge.write(into, packName, packs, names, files, icon, mergeDone);
			} catch (Exception e) {
				failure = e;
			}
			Path result = folder;
			Exception error = failure;
			Minecraft.getInstance().execute(() -> finishMerge(result, error, files.size(), into != null));
		}, "FreedomClient pack merge");
		thread.setDaemon(true);
		thread.start();
	}

	private void finishMerge(Path folder, Exception error, int count, boolean rewrite) {
		merging = false;
		if (closeWhenDone) {
			closeWhenDone = false;
			closeResources();
		}
		if (error != null || folder == null) {
			FreedomClient.LOGGER.warn("Merge failed", error);
			status("Could not write the pack: " + (error != null ? error.getMessage() : "unknown error"));
			return;
		}
		output = folder;
		dirty = false;
		saveSession();
		activate(folder);
		status((rewrite ? "Rewrote " : "Created ") + folder.getFileName() + " with " + count + " files. It is on now.");
		FreedomClient.LOGGER.info("Merged {} packs into {} ({} files)", titles.size(), folder, count);
	}

	/** Pone el paquete nuevo arriba del todo de los activos y recarga las texturas. */
	private static void activate(Path folder) {
		Minecraft client = Minecraft.getInstance();
		PackRepository repository = repository();
		repository.reload();
		String id = PackFiles.packId(folder);
		List<String> before = new ArrayList<>(repository.getSelectedIds());
		List<String> ids = new ArrayList<>(before);
		ids.remove(id);
		ids.add(id);
		repository.setSelected(ids);
		if (ids.equals(before)) client.reloadResourcePacks();
		else client.options.updateResourcePacks(repository);
	}

	// ------------------------------------------------------------------ miniaturas

	/** Miniatura de una cosa en ese paquete (o en el de Minecraft si es VANILLA), o null si no la tiene. */
	private PackFusionPage.Thumb thumbFor(String source, Identifier id) {
		PackResources pack = source.equals(VANILLA) ? vanilla : packAt(packIds.indexOf(source));
		if (pack == null) return null;
		return thumb(source + "|" + id, () -> {
			IoSupplier<InputStream> supplier = pack.getResource(PackType.CLIENT_RESOURCES, id);
			return supplier == null ? null : supplier.get();
		});
	}

	private PackFusionPage.Thumb iconThumb() {
		if (iconPack == null) return null;
		if (iconTexture != null) return thumbFor(iconPack, iconTexture);
		PackResources pack = packAt(packIds.indexOf(iconPack));
		if (pack == null) return null;
		return thumb("icon|" + iconPack, () -> {
			IoSupplier<InputStream> supplier = pack.getRootResource("pack.png");
			return supplier == null ? null : supplier.get();
		});
	}

	private PackResources packAt(int index) {
		return index >= 0 && index < resources.size() ? resources.get(index) : null;
	}

	@FunctionalInterface
	private interface Opener {
		InputStream open() throws Exception;
	}

	private PackFusionPage.Thumb thumb(String key, Opener opener) {
		if (thumbs.containsKey(key)) return thumbs.get(key);
		PackFusionPage.Thumb thumb = null;
		try (InputStream input = opener.open()) {
			if (input != null) {
				NativeImage image = NativeImage.read(input);
				Identifier texture = FreedomClient.id("merge/thumb_" + (thumbSerial++));
				thumb = new PackFusionPage.Thumb(texture, image.getWidth(), image.getHeight());
				Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(() -> "FreedomClient merge " + key, image));
			}
		} catch (Exception e) {
			FreedomClient.LOGGER.debug("No thumbnail for {}", key, e);
		}
		thumbs.put(key, thumb);
		return thumb;
	}

	private void releaseThumbs() {
		for (PackFusionPage.Thumb thumb : thumbs.values()) {
			if (thumb != null) Minecraft.getInstance().getTextureManager().release(thumb.texture());
		}
		thumbs.clear();
	}

	// ------------------------------------------------------------------ lo que se guarda

	/** Lo que se guarda en config/freedomclient-merge.json. */
	private static final class Session {
		List<String> packs = new ArrayList<>();
		Map<String, String> picks = new LinkedHashMap<>();
		String name;
		String iconPack;
		String iconTexture;
		String output;
		boolean dirty = true;
	}

	private void loadSession() {
		if (!Files.exists(SESSION)) return;
		try {
			Session session = GSON.fromJson(Files.readString(SESSION, StandardCharsets.UTF_8), Session.class);
			if (session == null) return;
			if (session.packs != null) for (String id : session.packs) if (repository().getPack(id) != null && !packIds.contains(id)) packIds.add(id);
			if (session.picks != null) {
				session.picks.forEach((key, value) -> {
					Identifier id = Identifier.tryParse(key);
					if (id != null && value != null) picks.put(id, value);
				});
			}
			if (session.name != null && !session.name.isBlank()) name.setText(session.name);
			iconPack = session.iconPack != null && packIds.contains(session.iconPack) ? session.iconPack : packIds.isEmpty() ? null : packIds.get(0);
			iconTexture = session.iconTexture != null && iconPack != null ? Identifier.tryParse(session.iconTexture) : null;
			if (session.output != null) {
				Path folder = Minecraft.getInstance().getResourcePackDirectory().resolve(session.output);
				if (Files.isDirectory(folder)) output = folder;
			}
			dirty = session.dirty || output == null;
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not read {}", SESSION, e);
		}
	}

	private void saveSession() {
		Session session = new Session();
		session.packs = new ArrayList<>(packIds);
		picks.forEach((id, source) -> session.picks.put(id.toString(), source));
		session.name = name.getText();
		session.iconPack = iconPack;
		session.iconTexture = iconTexture != null ? iconTexture.toString() : null;
		session.output = output != null ? output.getFileName().toString() : null;
		session.dirty = dirty;
		try {
			Files.writeString(SESSION, GSON.toJson(session), StandardCharsets.UTF_8);
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not save {}", SESSION, e);
		}
	}

	// ------------------------------------------------------------------ para las pruebas

	/** Añade un paquete a la lista (si no está). */
	public void addPack(String packId) {
		if (!packIds.contains(packId)) togglePack(packId);
	}

	/** Pasa a elegir; devuelve cuántas cosas hay entre todos los paquetes. */
	public int next() {
		openBrowse();
		return step == Step.BROWSE ? entries.size() : -1;
	}

	public void choose(Identifier id, String source) {
		pick(id, source);
	}

	public void show(String query, Identifier id) {
		category = PackFusionPage.categoryOf(id);
		search.setText(query);
		scroll.reset();
	}

	public void openWindow(Identifier id) {
		window = id;
	}

	public void closeWindow() {
		window = null;
	}

	public void setName(String text) {
		name.setText(text);
	}

	/** Escribe el paquete (o reescribe el de la última vez). */
	public void merge() {
		startMerge(output);
	}

	public boolean isMerging() {
		return merging;
	}

	public Path output() {
		return output;
	}

	public String sourceFor(Identifier id) {
		return sourceOf(id);
	}

	// ------------------------------------------------------------------ salir

	@Override
	public boolean keyPressed(int key, boolean control) {
		if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
			if (merging) return true;
			if (window != null) window = null;
			else if (step == Step.BROWSE) backToPick();
			else close();
			return true;
		}
		return false;
	}

	@Override
	public void closed() {
		finish();
	}

	private void close() {
		finish();
		onClose.run();
	}

	private void finish() {
		saveSession();
		closeResources();
		window = null;
	}

	private void closeResources() {
		if (merging) {
			// El hilo que escribe aún los usa: se cierran cuando acabe.
			closeWhenDone = true;
			return;
		}
		for (PackResources pack : resources) {
			try {
				pack.close();
			} catch (Exception ignored) {
			}
		}
		resources.clear();
		titles.clear();
		if (vanilla != null) {
			try {
				vanilla.close();
			} catch (Exception ignored) {
			}
			vanilla = null;
		}
		releaseThumbs();
	}

	private void status(String text) {
		status = text;
		statusUntil = System.currentTimeMillis() + 6000;
	}
}
