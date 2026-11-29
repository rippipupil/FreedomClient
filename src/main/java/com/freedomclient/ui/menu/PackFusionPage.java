package com.freedomclient.ui.menu;

import com.freedomclient.FreedomClient;
import com.freedomclient.pack.PackFiles;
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
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Fusión (pestaña Packs → Fusion): eliges tu paquete y otro (cualquiera de los que hay en Minecraft, en carpeta o
 * .zip, o el de Minecraft) y pasas cosas sueltas del otro al tuyo: texturas de objetos, bloques, armaduras, mobs,
 * partículas, interfaz y demás, y sonidos. Cada fila enseña cómo es en el otro y cómo es en el tuyo.
 */
public class PackFusionPage implements MenuPage {
	private static final int BAR = 14;
	private static final int ROW = 20;
	private static final int PANEL_W = 170;
	/** Miniaturas en memoria como mucho (las que salen de la lista se liberan). */
	private static final int THUMB_CACHE = 240;

	private enum Step { TARGET, SOURCE, BROWSE }

	/** Categorías por carpeta dentro de assets/&lt;mod&gt;/. */
	private static final String[][] CATEGORIES = {
			{"Items", "textures/item/"},
			{"Blocks", "textures/block/"},
			{"Armor & mobs", "textures/entity/", "textures/models/armor/"},
			{"Particles", "textures/particle/"},
			{"GUI", "textures/gui/", "textures/map/", "textures/font/"},
			{"Other", "textures/"},
			{"Sounds", "sounds/"},
	};

	private final Runnable onClose;
	/** Para pedir que se descomprima un .zip antes de usarlo como tu paquete (lo pregunta PacksPage). */
	private final Consumer<Pack> needsFolder;

	private Step step = Step.TARGET;
	private Path target;
	private String targetName;
	private String targetId;
	private int targetRes = 16;

	private Pack source;
	private PackResources sourceResources;
	private int sourceRes = 16;
	private final List<Identifier> entries = new ArrayList<>();

	private int category;
	private final TextField search = new TextField(32);
	private final ScrollArea scroll = new ScrollArea();
	private final ScrollArea packScroll = new ScrollArea();
	private final Set<Identifier> selected = new HashSet<>();
	private Identifier focused;
	private boolean scale = true;
	private boolean needsReload;
	private final Set<Identifier> copied = new HashSet<>();

	private record Thumb(Identifier texture, int width, int height) {
	}

	private final Map<String, Thumb> thumbs = new LinkedHashMap<>(64, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Thumb> eldest) {
			if (size() <= THUMB_CACHE) return false;
			if (eldest.getValue() != null) Minecraft.getInstance().getTextureManager().release(eldest.getValue().texture());
			return true;
		}
	};
	private int thumbSerial;

	private String status = "";
	private long statusUntil;

	public PackFusionPage(Runnable onClose, Consumer<Pack> needsFolder) {
		this.onClose = onClose;
		this.needsFolder = needsFolder;
	}

	private static PackRepository repository() {
		return Minecraft.getInstance().getResourcePackRepository();
	}

	// ------------------------------------------------------------------ dibujo

	@Override
	public void render(Ui ui, int x, int y, int w, int h) {
		switch (step) {
			case TARGET -> renderPackPicker(ui, x, y, w, h, true);
			case SOURCE -> renderPackPicker(ui, x, y, w, h, false);
			case BROWSE -> renderBrowser(ui, x, y, w, h);
		}
	}

	/** Paso 1 (tu paquete, el que recibe) y paso 2 (el otro, del que se coge). */
	private void renderPackPicker(Ui ui, int x, int y, int w, int h, boolean mine) {
		int left = button(ui, mine ? "< Packs" : "< Back", x, y, false, true, () -> {
			if (mine) close();
			else step = Step.TARGET;
		}) + 8;
		String title = mine ? "Fusion · 1/2 · Pick YOUR pack (it receives the things)"
				: "Fusion · 2/2 · Pick the pack to take things from (into " + targetName + ")";
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(title, w - (left - x)), left, y + 3, ThemeManager.text(), false);

		List<Pack> packs = new ArrayList<>();
		for (Pack pack : repository().getAvailablePacks()) {
			String id = pack.getId();
			if (com.freedomclient.pack.FreedomPack.isInternal(id) || id.equals(com.freedomclient.pack.FreedomPack.ID)) continue;
			if (mine ? PackFiles.location(id) == null : id.equals(targetId)) continue;
			// Los de cada mod (fijos y ocultos en la lista de vanilla) no son paquetes de texturas de verdad.
			if (!id.equals("vanilla") && (pack.isRequired() || pack.isFixedPosition())) continue;
			packs.add(pack);
		}
		// Primero los tuyos (carpetas y .zip), luego el de Minecraft y luego los demás que trae el juego.
		packs.sort(java.util.Comparator.comparingInt(PackFusionPage::group)
				.thenComparing(pack -> pack.getTitle().getString(), String.CASE_INSENSITIVE_ORDER));

		int listY = y + BAR + 8;
		int listH = h - BAR - 8;
		int cardH = 26;
		int offset = packScroll.begin(ui, x, listY, w, listH);
		for (int i = 0; i < packs.size(); i++) {
			Pack pack = packs.get(i);
			int cy = listY + i * (cardH + 3) - offset;
			if (cy + cardH < listY || cy > listY + listH) continue;
			boolean hovered = ui.hovered(x, cy, w, cardH) && ui.hovered(x, listY, w, listH);
			Draw.bevelPanel(ui.g, x, cy, w, cardH, hovered ? ThemeManager.cardHover() : ThemeManager.card(),
					hovered ? ThemeManager.highlight() : ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.4F));
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(pack.getTitle().getString(), w - 120), x + 8, cy + 4, ThemeManager.text(), false);
			String kind = kind(pack);
			ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(pack.getDescription().getString().replace('\n', ' '), w - 120), x + 8, cy + 14,
					ThemeManager.textMuted(), false);
			ui.g.drawString(ui.font, kind, x + w - 8 - ui.font.width(kind), cy + 9, ThemeManager.accent(), false);
			int top = Math.max(cy, listY);
			int bottom = Math.min(cy + cardH, listY + listH);
			if (bottom > top) {
				ui.click(x, top, w, bottom - top, (mx, my, b) -> {
					if (mine) pickTarget(pack);
					else pickSource(pack);
					ui.playClick();
					return true;
				});
			}
		}
		if (packs.isEmpty()) {
			String empty = mine ? "You have no packs of your own yet: create one with + New pack first." : "There are no other packs.";
			ui.g.drawString(ui.font, empty, x + 4, listY + 4, ThemeManager.textMuted(), false);
		}
		packScroll.end(ui, x, listY, w, listH, packs.size() * (cardH + 3));
	}

	private static int group(Pack pack) {
		if (PackFiles.location(pack.getId()) != null) return 0;
		return pack.getId().equals("vanilla") ? 1 : 2;
	}

	private static String kind(Pack pack) {
		Path location = PackFiles.location(pack.getId());
		if (location == null) return pack.getId().equals("vanilla") ? "Minecraft" : "Built in";
		return PackFiles.isZip(location) ? ".zip" : "Folder";
	}

	private void renderBrowser(Ui ui, int x, int y, int w, int h) {
		// Barra: volver, de dónde a dónde, y la resolución.
		int left = button(ui, "< Back", x, y, false, true, this::backToSource) + 8;
		String title = "Fusion · " + source.getTitle().getString() + " (" + sourceRes + "x)  →  " + targetName + " (" + targetRes + "x)";
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(title, w - (left - x) - 70), left, y + 3, ThemeManager.text(), false);
		rightButton(ui, "Done", x + w, y, true, true, this::close);

		int top = y + BAR + 6;
		// Categorías.
		int cx = x;
		for (int i = 0; i < CATEGORIES.length; i++) {
			String label = CATEGORIES[i][0];
			int cw = ui.font.width(label) + 10;
			int index = i;
			chip(ui, label, cx, top, cw, category == i, () -> {
				category = index;
				scroll.reset();
			});
			cx += cw + 3;
		}
		int listX = x;
		int listW = w - PANEL_W - 10;
		search.render(ui, listX, top + 16, Math.min(160, listW), 13, "Search...");
		int listY = top + 33;
		int listH = y + h - listY;
		Draw.panel(ui.g, listX - 1, listY - 1, listW + 2, listH + 2, ThemeManager.shade(), ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.5F));

		List<Identifier> shown = filtered();
		int offset = scroll.begin(ui, listX, listY, listW, listH);
		int first = Math.max(0, offset / ROW);
		int last = Math.min(shown.size(), (offset + listH) / ROW + 1);
		for (int i = first; i < last; i++) {
			renderRow(ui, shown.get(i), listX, listY + i * ROW - offset, listW, listY, listH);
		}
		if (shown.isEmpty()) ui.g.drawString(ui.font, "Nothing here.", listX + 4, listY + 4, ThemeManager.textMuted(), false);
		scroll.end(ui, listX, listY, listW, listH, shown.size() * ROW);

		renderPanel(ui, x + w - PANEL_W, top + 16, PANEL_W, y + h - top - 16, shown);
	}

	private void renderRow(Ui ui, Identifier id, int x, int y, int w, int clipY, int clipH) {
		boolean isSelected = selected.contains(id);
		boolean hovered = ui.hovered(x, y, w, ROW) && ui.hovered(x, clipY, w, clipH);
		if (id.equals(focused) || hovered) {
			ui.g.fill(x, y, x + w, y + ROW, id.equals(focused) ? ThemeManager.withAlpha(ThemeManager.accent(), 0.3F) : ThemeManager.cardHover());
		}
		// Casilla para elegir varias.
		ui.g.fill(x + 3, y + 5, x + 13, y + 15, ThemeManager.border());
		ui.g.fill(x + 4, y + 6, x + 12, y + 14, isSelected ? ThemeManager.accent() : ThemeManager.shade());
		boolean sound = id.getPath().endsWith(".ogg");
		if (sound) {
			ui.g.drawString(ui.font, "♪", x + 20, y + 6, ThemeManager.accent(), false);
		} else {
			drawThumb(ui, sourceThumb(id), x + 17, y + 2, 16);
		}
		ui.g.drawString(ui.font, "→", x + 36, y + 6, ThemeManager.textMuted(), false);
		if (!sound) {
			Thumb mine = targetThumb(id);
			if (mine != null) drawThumb(ui, mine, x + 45, y + 2, 16);
			else emptySlot(ui, x + 45, y + 2, 16);
		}
		String name = displayName(id);
		int nameX = x + 66;
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(name, w - (nameX - x) - 40), nameX, y + 6,
				copied.contains(id) ? ThemeManager.accent() : ThemeManager.text(), false);

		int top = Math.max(y, clipY);
		int bottom = Math.min(y + ROW, clipY + clipH);
		if (bottom <= top) return;
		ui.click(x, top, w, bottom - top, (mx, my, b) -> {
			if (mx < x + 15) {
				if (!selected.remove(id)) selected.add(id);
			} else {
				focused = id;
			}
			return true;
		});
		// Botón de pasar esta sola.
		int bx = x + w - 34;
		boolean over = ui.hovered(bx, y + 4, 30, 12);
		Draw.panel(ui.g, bx, y + 4, 30, 12, over ? ThemeManager.highlight() : ThemeManager.card(), ThemeManager.accent());
		ui.g.drawString(ui.font, "Add", bx + 6, y + 6, over ? ThemeManager.onAccent() : ThemeManager.text(), false);
		if (y + 4 >= clipY && y + 16 <= clipY + clipH) {
			ui.click(bx, y + 4, 30, 12, (mx, my, b) -> {
				copy(List.of(id));
				ui.playClick();
				return true;
			});
		}
	}

	private void renderPanel(Ui ui, int x, int y, int w, int h, List<Identifier> shown) {
		int cursor = y;
		if (focused != null && !focused.getPath().endsWith(".ogg")) {
			int size = Math.min(72, (w - 12) / 2);
			ui.g.drawString(ui.font, "Theirs", x, cursor, ThemeManager.textMuted(), false);
			ui.g.drawString(ui.font, "Yours", x + size + 12, cursor, ThemeManager.textMuted(), false);
			cursor += 10;
			ui.g.fill(x, cursor, x + size, cursor + size, 0xFF3A3A40);
			ui.g.fill(x + size + 12, cursor, x + size * 2 + 12, cursor + size, 0xFF3A3A40);
			drawThumb(ui, sourceThumb(focused), x, cursor, size);
			Thumb mine = targetThumb(focused);
			if (mine != null) drawThumb(ui, mine, x + size + 12, cursor, size);
			else {
				String none = "Not in yours";
				ui.g.drawString(ui.font, none, x + size + 12 + (size - ui.font.width(none)) / 2, cursor + size / 2 - 4, ThemeManager.textMuted(), false);
			}
			cursor += size + 4;
			Thumb theirs = sourceThumb(focused);
			if (theirs != null) {
				String dims = theirs.width() + "x" + theirs.height() + (mine != null ? "  /  " + mine.width() + "x" + mine.height() : "");
				ui.g.drawString(ui.font, dims, x, cursor, ThemeManager.textMuted(), false);
			}
			cursor += 12;
		}
		if (focused != null) {
			chip(ui, "Add this one", x, cursor, w, false, () -> copy(List.of(focused)));
			cursor += 16;
		}
		chip(ui, "Add selected (" + selected.size() + ")", x, cursor, w, !selected.isEmpty(), () -> copy(new ArrayList<>(selected)));
		cursor += 16;
		int half = (w - 4) / 2;
		chip(ui, "Select all", x, cursor, half, false, () -> selected.addAll(shown));
		chip(ui, "Clear", x + half + 4, cursor, half, false, selected::clear);
		cursor += 20;
		if (sourceRes != targetRes) {
			chip(ui, "Match " + targetRes + "x: " + (scale ? "on" : "off"), x, cursor, w, scale, () -> scale = !scale);
			cursor += 14;
			for (String line : wrap(ui, "Resizes their " + sourceRes + "x textures to your " + targetRes + "x.", w)) {
				ui.g.drawString(ui.font, line, x, cursor, ThemeManager.textMuted(), false);
				cursor += 10;
			}
			cursor += 2;
		}
		if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
			cursor += 4;
			for (String line : wrap(ui, status, w)) {
				ui.g.drawString(ui.font, line, x, cursor, ThemeManager.accent(), false);
				cursor += 10;
			}
		}
	}

	// ------------------------------------------------------------------ miniaturas

	/** Dibuja una miniatura dentro de un cuadrado: las animadas (tiras de cuadros) con su primer cuadro y las demás enteras. */
	private void drawThumb(Ui ui, Thumb thumb, int x, int y, int size) {
		if (thumb == null) return;
		int tw = thumb.width();
		int th = thumb.height();
		int regionH = th > tw && th % tw == 0 ? tw : th;
		int drawW = size;
		int drawH = size;
		if (tw > regionH) drawH = Math.max(1, size * regionH / tw);
		else if (regionH > tw) drawW = Math.max(1, size * tw / regionH);
		ui.g.blit(RenderPipelines.GUI_TEXTURED, thumb.texture(), x + (size - drawW) / 2, y + (size - drawH) / 2, 0.0F, 0.0F, drawW, drawH,
				tw, regionH, tw, th);
	}

	/** Hueco de "aún no está en tu paquete": un cuadro tenue con un +. */
	private static void emptySlot(Ui ui, int x, int y, int size) {
		int line = ThemeManager.withAlpha(ThemeManager.textMuted(), 0.45F);
		for (int i = 0; i < size; i += 3) {
			ui.g.fill(x + i, y, x + Math.min(size, i + 2), y + 1, line);
			ui.g.fill(x + i, y + size - 1, x + Math.min(size, i + 2), y + size, line);
			ui.g.fill(x, y + i, x + 1, y + Math.min(size, i + 2), line);
			ui.g.fill(x + size - 1, y + i, x + size, y + Math.min(size, i + 2), line);
		}
		int c = size / 2;
		ui.g.fill(x + c - 3, y + c - 1, x + c + 3, y + c, line);
		ui.g.fill(x + c - 1, y + c - 3, x + c, y + c + 3, line);
	}

	private Thumb sourceThumb(Identifier id) {
		return thumb("s:" + id, () -> {
			var supplier = sourceResources.getResource(PackType.CLIENT_RESOURCES, id);
			return supplier == null ? null : supplier.get();
		});
	}

	private Thumb targetThumb(Identifier id) {
		Path file = PackFiles.textureFile(target, id);
		return thumb("t:" + id, () -> Files.exists(file) ? Files.newInputStream(file) : null);
	}

	@FunctionalInterface
	private interface Opener {
		InputStream open() throws Exception;
	}

	private Thumb thumb(String key, Opener opener) {
		if (thumbs.containsKey(key)) return thumbs.get(key);
		Thumb thumb = null;
		try (InputStream input = opener.open()) {
			if (input != null) {
				NativeImage image = NativeImage.read(input);
				Identifier texture = FreedomClient.id("fusion/thumb_" + (thumbSerial++));
				thumb = new Thumb(texture, image.getWidth(), image.getHeight());
				Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(() -> "FreedomClient fusion " + key, image));
			}
		} catch (Exception e) {
			FreedomClient.LOGGER.debug("No thumbnail for {}", key, e);
		}
		thumbs.put(key, thumb);
		return thumb;
	}

	private void forgetThumb(String key) {
		Thumb thumb = thumbs.remove(key);
		if (thumb != null) Minecraft.getInstance().getTextureManager().release(thumb.texture());
	}

	// ------------------------------------------------------------------ pasos

	private void pickTarget(Pack pack) {
		Path location = PackFiles.location(pack.getId());
		if (location == null) return;
		if (PackFiles.isZip(location)) {
			// Primero se descomprime (PacksPage lo pregunta) y luego se vuelve aquí con la carpeta.
			needsFolder.accept(pack);
			return;
		}
		useTarget(location, pack.getTitle().getString());
	}

	/** Tu paquete (una carpeta): lo usa también PacksPage después de descomprimir un .zip. */
	public void useTarget(Path folder, String name) {
		target = folder;
		targetName = name;
		targetId = PackFiles.packId(folder);
		targetRes = PackFiles.resolution(folder);
		step = Step.SOURCE;
		packScroll.reset();
	}

	private void pickSource(Pack pack) {
		closeSource();
		try {
			sourceResources = pack.open();
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not open the pack {}", pack.getId(), e);
			status("Could not open that pack");
			return;
		}
		source = pack;
		sourceRes = PackFiles.resolution(sourceResources);
		scale = true;
		entries.clear();
		for (String namespace : sourceResources.getNamespaces(PackType.CLIENT_RESOURCES)) {
			for (String folder : new String[] {"textures", "sounds"}) {
				sourceResources.listResources(PackType.CLIENT_RESOURCES, namespace, folder, (id, supplier) -> {
					String path = id.getPath();
					if (path.endsWith(".png") || path.endsWith(".ogg")) entries.add(id);
				});
			}
		}
		entries.sort((a, b) -> {
			boolean va = a.getNamespace().equals("minecraft");
			boolean vb = b.getNamespace().equals("minecraft");
			if (va != vb) return va ? -1 : 1;
			return a.getPath().compareTo(b.getPath());
		});
		selected.clear();
		copied.clear();
		focused = null;
		category = 0;
		scroll.reset();
		step = Step.BROWSE;
	}

	private void backToSource() {
		closeSource();
		step = Step.SOURCE;
	}

	private List<Identifier> filtered() {
		String query = search.getText().toLowerCase(Locale.ROOT).trim();
		List<Identifier> list = new ArrayList<>();
		for (Identifier id : entries) {
			if (categoryOf(id) != category) continue;
			if (!query.isEmpty() && !displayName(id).toLowerCase(Locale.ROOT).contains(query)) continue;
			list.add(id);
		}
		return list;
	}

	/** Categoría de un archivo: la primera cuya carpeta encaja ("Other" se queda con el resto de texturas). */
	private static int categoryOf(Identifier id) {
		String path = id.getPath();
		for (int i = 0; i < CATEGORIES.length; i++) {
			if (CATEGORIES[i][0].equals("Other")) continue;
			for (int j = 1; j < CATEGORIES[i].length; j++) {
				if (path.startsWith(CATEGORIES[i][j])) return i;
			}
		}
		return path.startsWith("textures/") ? otherIndex() : CATEGORIES.length - 1;
	}

	private static int otherIndex() {
		for (int i = 0; i < CATEGORIES.length; i++) {
			if (CATEGORIES[i][0].equals("Other")) return i;
		}
		return 0;
	}

	/** "textures/item/diamond_sword.png" → "Diamond sword" (y la carpeta si está más adentro). */
	private static String displayName(Identifier id) {
		String path = id.getPath();
		String relative = path;
		for (String[] cat : CATEGORIES) {
			for (int j = 1; j < cat.length; j++) {
				if (path.startsWith(cat[j]) && cat[j].length() > ("textures/".length()) || path.startsWith(cat[j]) && cat[0].equals("Sounds")) {
					relative = path.substring(cat[j].length());
				}
			}
		}
		if (relative.equals(path) && path.startsWith("textures/")) relative = path.substring("textures/".length());
		relative = relative.replace(".png", "").replace(".ogg", "").replace('_', ' ');
		if (!relative.isEmpty()) relative = Character.toUpperCase(relative.charAt(0)) + relative.substring(1);
		return id.getNamespace().equals("minecraft") ? relative : relative + " (" + id.getNamespace() + ")";
	}

	// ------------------------------------------------------------------ copiar

	private void copy(List<Identifier> ids) {
		int done = 0;
		String error = null;
		for (Identifier id : ids) {
			try {
				PackFiles.copy(sourceResources, id, target, sourceRes, targetRes, scale);
				copied.add(id);
				forgetThumb("t:" + id);
				done++;
			} catch (Exception e) {
				FreedomClient.LOGGER.warn("Could not copy {} into {}", id, target, e);
				error = e.getMessage();
			}
		}
		if (done > 0) needsReload = true;
		selected.removeAll(copied);
		if (error != null) status("Added " + done + ", some failed: " + error);
		else status(done == 1 ? "Added to " + targetName + "." : "Added " + done + " things to " + targetName + ".");
	}

	// ------------------------------------------------------------------ para las pruebas

	/** Elige como "el otro" el paquete con ese id (por ejemplo "vanilla"). */
	public boolean chooseSource(String packId) {
		Pack pack = repository().getPack(packId);
		if (pack == null) return false;
		pickSource(pack);
		return step == Step.BROWSE;
	}

	/** Enseña la categoría de esa textura, filtrada por {@code query}, con ella a la vista en el panel. */
	public void show(String query, Identifier id) {
		category = categoryOf(id);
		search.setText(query);
		focused = id;
		scroll.reset();
	}

	public void select(Identifier id) {
		selected.add(id);
	}

	/** Pasa esas cosas del otro paquete al tuyo; devuelve cuántas había en el otro. */
	public int add(Identifier... ids) {
		List<Identifier> present = new ArrayList<>();
		for (Identifier id : ids) {
			if (entries.contains(id)) present.add(id);
		}
		copy(present);
		return present.size();
	}

	public int entryCount() {
		return entries.size();
	}

	public int sourceResolution() {
		return sourceRes;
	}

	// ------------------------------------------------------------------ salir

	@Override
	public boolean keyPressed(int key, boolean control) {
		if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
			if (step == Step.BROWSE) backToSource();
			else if (step == Step.SOURCE) step = Step.TARGET;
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

	/** Recarga las texturas si se ha pasado algo y tu paquete está puesto, y libera lo abierto. */
	private void finish() {
		closeSource();
		for (Thumb thumb : thumbs.values()) {
			if (thumb != null) Minecraft.getInstance().getTextureManager().release(thumb.texture());
		}
		thumbs.clear();
		if (needsReload) {
			needsReload = false;
			if (repository().getSelectedIds().contains(targetId)) Minecraft.getInstance().reloadResourcePacks();
		}
	}

	private void closeSource() {
		if (sourceResources != null) {
			try {
				sourceResources.close();
			} catch (Exception ignored) {
			}
			sourceResources = null;
		}
		// Las miniaturas del otro paquete ya no valen.
		thumbs.entrySet().removeIf(entry -> {
			if (!entry.getKey().startsWith("s:")) return false;
			if (entry.getValue() != null) Minecraft.getInstance().getTextureManager().release(entry.getValue().texture());
			return true;
		});
	}

	private void status(String text) {
		status = text;
		statusUntil = System.currentTimeMillis() + 5000;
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

	private static void rightButton(Ui ui, String label, int right, int y, boolean primary, boolean enabled, Runnable action) {
		button(ui, label, right - ui.font.width(label) - 12, y, primary, enabled, action);
	}

	private static void chip(Ui ui, String label, int x, int y, int w, boolean selected, Runnable action) {
		boolean hovered = ui.hovered(x, y, w, 13);
		int fill = selected ? ThemeManager.accent() : hovered ? ThemeManager.cardHover() : ThemeManager.card();
		Draw.panel(ui.g, x, y, w, 13, fill, selected ? ThemeManager.highlight() : ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.4F));
		String shown = ui.font.plainSubstrByWidth(label, w - 4);
		int lw = ui.font.width(shown);
		ui.g.drawString(ui.font, shown, x + (w - lw) / 2, y + 3, selected ? ThemeManager.onAccent() : ThemeManager.text(), false);
		ui.click(x, y, w, 13, (mx, my, b) -> {
			action.run();
			ui.playClick();
			return true;
		});
	}

	private static List<String> wrap(Ui ui, String text, int width) {
		List<String> lines = new ArrayList<>();
		String rest = text;
		while (!rest.isEmpty() && lines.size() < 4) {
			String line = ui.font.plainSubstrByWidth(rest, width);
			if (line.length() < rest.length()) {
				int space = line.lastIndexOf(' ');
				if (space > 0) line = line.substring(0, space);
			}
			if (line.isEmpty()) break;
			lines.add(line);
			rest = rest.substring(line.length()).trim();
		}
		return lines;
	}
}
