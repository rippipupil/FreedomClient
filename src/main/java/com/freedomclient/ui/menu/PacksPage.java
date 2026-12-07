package com.freedomclient.ui.menu;

import com.freedomclient.FreedomClient;
import com.freedomclient.pack.PackFiles;
import com.freedomclient.ui.Draw;
import com.freedomclient.ui.NeonStyle;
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
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.util.Util;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pestaña Packs: los paquetes de texturas como tarjetas con su icono, nombre y descripción. Clic en una tarjeta para
 * ponerla o quitarla; las puestas salen arriba en orden (la primera manda sobre las demás) y se pueden subir y bajar.
 * Los cambios no se aplican hasta pulsar "Apply", que recarga las texturas una sola vez.
 */
public class PacksPage implements MenuPage {
	private static final int BAR_HEIGHT = 14;
	private static final int CARD_HEIGHT = 40;
	private static final int GAP = 4;
	private static final Identifier UNKNOWN_ICON = Identifier.withDefaultNamespace("textures/misc/unknown_pack.png");

	private final ScrollArea scroll = new ScrollArea();
	private final TextField search = new TextField(32);
	/** Packs elegidos en el orden del juego (el primero es el de más abajo; el último manda sobre todos). */
	private final List<String> pending = new ArrayList<>();
	private final Map<String, Icon> icons = new HashMap<>();
	private boolean loaded;

	// Editor de texturas (Edit en un paquete propio) y lo que se le pregunta antes de abrirlo.
	private TextureEditorPage editor;
	/** Fusión abierta (pasar cosas de otro paquete al tuyo). */
	private PackFusionPage fusion;
	/** Efectos de encantamiento abiertos. */
	private EnchantEffectsPage effects;
	/** Merge abierto (juntar varios paquetes en uno nuevo). */
	private PackMergePage merge;
	/** Qué hacer con la carpeta al descomprimir el .zip de pendingZip (abrir el editor o seguir con la fusión). */
	private java.util.function.Consumer<Path> afterUnzip;
	/** Paquete .zip que hay que descomprimir para poder editarlo (se pregunta antes). */
	private Path pendingZip;
	private String pendingZipName;
	/** Panel de "+ New pack" abierto. */
	private boolean creating;
	private final TextField newName = new TextField(40);
	private int newResolution = 16;
	private String problem = "";

	private record Icon(Identifier id, int width, int height) {
	}

	private static PackRepository repository() {
		return Minecraft.getInstance().getResourcePackRepository();
	}

	/** Vuelve a leer lo que está puesto ahora en el juego (descarta lo no aplicado). */
	private void load() {
		loaded = true;
		pending.clear();
		pending.addAll(repository().getSelectedIds());
	}

	private boolean changed() {
		return !pending.equals(new ArrayList<>(repository().getSelectedIds()));
	}

	/** Packs que el jugador puede poner o quitar (los obligatorios, como Minecraft y FreedomClient, y los internos no salen). */
	private static List<Pack> choosable() {
		List<Pack> packs = new ArrayList<>();
		for (Pack pack : repository().getAvailablePacks()) {
			if (!pack.isRequired() && !pack.isFixedPosition() && !com.freedomclient.pack.FreedomPack.isInternal(pack.getId())) packs.add(pack);
		}
		packs.sort((a, b) -> a.getTitle().getString().compareToIgnoreCase(b.getTitle().getString()));
		return packs;
	}

	@Override
	public void render(Ui ui, int x, int y, int w, int h) {
		if (editor != null) {
			editor.render(ui, x, y, w, h);
			return;
		}
		if (!loaded) load();
		if (pendingZip != null) {
			renderUnzip(ui, x, y, w, h);
			return;
		}
		if (fusion != null) {
			fusion.render(ui, x, y, w, h);
			return;
		}
		if (effects != null) {
			effects.render(ui, x, y, w, h);
			return;
		}
		if (merge != null) {
			merge.render(ui, x, y, w, h);
			return;
		}
		if (creating) {
			renderCreate(ui, x, y, w, h);
			return;
		}
		renderBar(ui, x, y, w);
		int listY = y + BAR_HEIGHT + 6;
		int listH = h - BAR_HEIGHT - 6;

		String query = search.getText().toLowerCase(Locale.ROOT).trim();
		List<Pack> all = choosable();
		// Puestos arriba, del que más manda al que menos; debajo, los demás.
		List<Pack> selected = new ArrayList<>();
		for (int i = pending.size() - 1; i >= 0; i--) {
			Pack pack = repository().getPack(pending.get(i));
			if (pack != null && all.contains(pack)) selected.add(pack);
		}
		List<Pack> available = all.stream().filter(pack -> !pending.contains(pack.getId())).toList();

		int offset = scroll.begin(ui, x, listY, w, listH);
		int cursor = 0;
		if (query.isEmpty()) {
			renderEffectsCard(ui, x, listY - offset, w, listY, listH);
			cursor += CARD_HEIGHT + GAP * 2;
		}
		cursor = section(ui, "Active (top wins)", x, listY + cursor - offset, w, listY, listH) + cursor;
		if (selected.isEmpty()) {
			ui.g.drawString(ui.font, "No packs on: click a pack below to add it.", x + 4, listY + cursor - offset + 2, ThemeManager.textMuted(), false);
			cursor += 14;
		}
		for (int i = 0; i < selected.size(); i++) {
			Pack pack = selected.get(i);
			if (!matches(pack, query)) continue;
			renderCard(ui, pack, i + 1, i > 0, i < selected.size() - 1, x, listY + cursor - offset, w, listY, listH);
			cursor += CARD_HEIGHT + GAP;
		}
		cursor += GAP;
		cursor = section(ui, "Available", x, listY + cursor - offset, w, listY, listH) + cursor;
		int shown = 0;
		for (Pack pack : available) {
			if (!matches(pack, query)) continue;
			renderCard(ui, pack, 0, false, false, x, listY + cursor - offset, w, listY, listH);
			cursor += CARD_HEIGHT + GAP;
			shown++;
		}
		if (shown == 0) {
			String message = available.isEmpty() ? "Drop pack files in the folder (Folder button) and press Refresh." : "No packs match your search.";
			ui.g.drawString(ui.font, message, x + 4, listY + cursor - offset + 2, ThemeManager.textMuted(), false);
			cursor += 14;
		}
		scroll.end(ui, x, listY, w, listH, cursor);
	}

	/** Entrada destacada arriba de la lista: los efectos de encantamiento del cliente, con su vista previa. */
	private void renderEffectsCard(Ui ui, int x, int y, int w, int clipY, int clipH) {
		if (y + CARD_HEIGHT < clipY || y > clipY + clipH) return;
		boolean hovered = ui.hovered(x, y, w, CARD_HEIGHT);
		float hover = ui.animate("pack:effects", hovered ? 1.0F : 0.0F);
		int fill = ThemeManager.mix(ThemeManager.mix(ThemeManager.card(), 0xFFFF8CC8, 0.12F), ThemeManager.cardHover(), hover * 0.6F);
		Draw.bevelPanel(ui.g, x, y, w, CARD_HEIGHT, fill, ThemeManager.mix(ThemeManager.accent(), ThemeManager.highlight(), hover));
		ui.g.fill(x + 4, y + 4, x + 36, y + 36, 0xFF0B0B10);
		int glint = com.freedomclient.module.visual.GlintStyles.TEXTURE_SIZE;
		ui.g.blit(RenderPipelines.GUI_TEXTURED, com.freedomclient.module.visual.GlintStyles.texture("Blossom", false), x + 4, y + 4, 0.0F, 0.0F, 32, 32,
				glint, glint, glint, glint);
		int textX = x + 42;
		String current = com.freedomclient.module.visual.VisualsModule.glintColor();
		String state = "On: " + (current.equals("Vanilla") ? "Default" : current);
		int textW = w - (textX - x) - ui.font.width(state) - 10;
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth("Enchant effects", textW), textX, y + 5, ThemeManager.text(), false);
		List<String> lines = wrap(ui, "Blossom, Night, Aurora, Frost, Ember, Storm and colors for the enchantment glint, with a live preview.", textW, 2);
		for (int i = 0; i < lines.size(); i++) ui.g.drawString(ui.font, lines.get(i), textX, y + 16 + i * 10, ThemeManager.textMuted(), false);
		ui.g.drawString(ui.font, state, x + w - 6 - ui.font.width(state), y + 16, ThemeManager.accent(), false);
		ui.click(x, y, w, CARD_HEIGHT, (mx, my, b) -> {
			openEffects();
			ui.playClick();
			return true;
		});
	}

	/** Abre los efectos de encantamiento (también lo usan las pruebas). */
	public EnchantEffectsPage openEffects() {
		effects = new EnchantEffectsPage(() -> effects = null);
		return effects;
	}

	private static boolean matches(Pack pack, String query) {
		return query.isEmpty() || pack.getTitle().getString().toLowerCase(Locale.ROOT).contains(query)
				|| pack.getDescription().getString().toLowerCase(Locale.ROOT).contains(query);
	}

	/** Título de sección; devuelve cuánto baja el cursor. */
	private static int section(Ui ui, String title, int x, int y, int w, int clipY, int clipH) {
		if (y + 12 > clipY && y < clipY + clipH) {
			ui.g.drawString(ui.font, title, x + 1, y + 2, ThemeManager.accent(), false);
			ui.g.fill(x + ui.font.width(title) + 6, y + 6, x + w, y + 7, ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.5F));
		}
		return 14;
	}

	/** Barra de arriba: buscador, abrir la carpeta, volver a buscar packs y aplicar. */
	private void renderBar(Ui ui, int x, int y, int w) {
		int right = x + w;
		boolean dirty = changed();
		right = button(ui, dirty ? "Apply" : "Applied", right, y, dirty, dirty, () -> apply(ui.minecraft));
		right = button(ui, "Undo", right - 3, y, false, dirty, this::load);
		right = button(ui, "Refresh", right - 3, y, false, true, () -> {
			repository().reload();
			pending.removeIf(id -> !repository().isAvailable(id));
		});
		right = button(ui, "Folder", right - 3, y, false, true,
				() -> Util.getPlatform().openPath(ui.minecraft.getResourcePackDirectory()));
		right = button(ui, "Merge", right - 3, y, false, true, this::openMerge);
		right = button(ui, "Fusion", right - 3, y, false, true, this::openFusion);
		right = button(ui, "+ New", right - 3, y, false, true, () -> {
			creating = true;
			problem = "";
			newName.setText("My Pack");
		});
		int searchW = Math.max(60, right - 4 - x);
		search.render(ui, x, y + 1, Math.min(searchW, 140), BAR_HEIGHT - 2, "Search...");
	}

	/** Botón alineado a la derecha que acaba en {@code right}; devuelve su borde izquierdo. */
	private static int button(Ui ui, String label, int right, int y, boolean primary, boolean enabled, Runnable action) {
		int width = ui.font.width(label) + 12;
		int bx = right - width;
		boolean hovered = enabled && ui.hovered(bx, y, width, BAR_HEIGHT);
		int fill = primary ? (hovered ? ThemeManager.highlight() : ThemeManager.accent()) : hovered ? ThemeManager.cardHover() : ThemeManager.card();
		Draw.bevelPanel(ui.g, bx, y, width, BAR_HEIGHT, fill, primary ? ThemeManager.accent() : ThemeManager.border());
		int text = primary ? ThemeManager.onAccent() : enabled ? ThemeManager.text() : ThemeManager.textMuted();
		ui.g.drawString(ui.font, label, bx + 6, y + 3, text, false);
		if (enabled) {
			ui.click(bx, y, width, BAR_HEIGHT, (mx, my, b) -> {
				action.run();
				ui.playClick();
				return true;
			});
		}
		return bx;
	}

	/** Aplica los packs elegidos: se guardan en las opciones y se recargan las texturas (solo si ha cambiado algo). */
	private void apply(Minecraft client) {
		PackRepository repository = repository();
		List<String> ids = new ArrayList<>();
		// Los obligatorios y fijos (Minecraft, los de los mods) se mantienen donde estaban.
		for (Pack pack : repository.getSelectedPacks()) {
			if (pack.isRequired() || pack.isFixedPosition()) ids.add(pack.getId());
		}
		for (String id : pending) {
			if (!ids.contains(id)) ids.add(id);
		}
		repository.setSelected(ids);
		client.options.updateResourcePacks(repository);
		load();
	}

	private void renderCard(Ui ui, Pack pack, int rank, boolean canUp, boolean canDown, int x, int y, int w, int clipY, int clipH) {
		if (y + CARD_HEIGHT < clipY || y > clipY + clipH) return;
		String id = pack.getId();
		boolean on = rank > 0;
		boolean hovered = ui.hovered(x, y, w, CARD_HEIGHT);
		float hover = ui.animate("pack:" + id, hovered ? 1.0F : 0.0F);
		int base = on ? ThemeManager.mix(ThemeManager.card(), ThemeManager.accent(), 0.22F) : ThemeManager.card();
		int fill = ThemeManager.mix(base, ThemeManager.cardHover(), hover * 0.6F);
		int border = on ? ThemeManager.accent() : ThemeManager.mix(ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.45F), ThemeManager.highlight(), hover);
		Draw.bevelPanel(ui.g, x, y, w, CARD_HEIGHT, fill, border);
		if (on) {
			// Borde doble para los que están puestos.
			ui.g.renderOutline(x + 2, y + 2, w - 4, CARD_HEIGHT - 4, ThemeManager.withAlpha(ThemeManager.accent(), 0.45F));
			if (NeonStyle.on()) NeonStyle.frame(ui.g, x, y, w, CARD_HEIGHT, (x + y) / 700.0 + NeonStyle.flow() * 0.5, 0.5, 0.9F);
		}

		Icon icon = icon(pack);
		ui.g.fill(x + 4, y + 4, x + 36, y + 36, ThemeManager.shade());
		ui.g.blit(RenderPipelines.GUI_TEXTURED, icon.id(), x + 4, y + 4, 0.0F, 0.0F, 32, 32, icon.width(), icon.height(), icon.width(), icon.height());

		int textX = x + 42;
		int rightSpace = on ? 44 : 34;
		boolean editable = PackFiles.location(id) != null;
		int textW = w - (textX - x) - rightSpace - (editable ? 34 : 0);
		String title = ui.font.plainSubstrByWidth(pack.getTitle().getString(), textW);
		ui.g.drawString(ui.font, title, textX, y + 5, ThemeManager.text(), false);
		// Descripción en dos líneas como mucho.
		List<String> lines = wrap(ui, pack.getDescription().getString().replace('\n', ' '), textW, 2);
		for (int i = 0; i < lines.size(); i++) {
			ui.g.drawString(ui.font, lines.get(i), textX, y + 16 + i * 10, ThemeManager.textMuted(), false);
		}
		if (!pack.getCompatibility().isCompatible()) {
			ui.g.drawString(ui.font, "!", x + 38, y + 4, 0xFFFF5555, false);
			if (hovered) ui.tooltip("Made for another Minecraft version: it may look wrong.");
		}

		// Derecha: el puesto (#1 manda) con flechas para cambiar el orden, o "+" para ponerlo.
		int rx = x + w - rightSpace;
		if (on) {
			String label = "#" + rank;
			ui.g.drawString(ui.font, label, rx + 4, y + 16, ThemeManager.accent(), false);
			arrow(ui, rx + 26, y + 6, true, canUp, () -> move(id, 1));
			arrow(ui, rx + 26, y + 24, false, canDown, () -> move(id, -1));
		} else {
			ui.g.drawString(ui.font, "+ Add", rx - 2, y + 16, hovered ? ThemeManager.highlight() : ThemeManager.textMuted(), false);
		}

		ui.click(x, y, w, CARD_HEIGHT, (mx, my, b) -> {
			if (on) pending.remove(id);
			else pending.add(id);
			ui.playClick();
			return true;
		});
		if (on) {
			// Las flechas se registran después para tener prioridad sobre la tarjeta.
			if (canUp) registerArrow(ui, rx + 26, y + 6, () -> move(id, 1));
			if (canDown) registerArrow(ui, rx + 26, y + 24, () -> move(id, -1));
		}
		if (editable) {
			// Editar sus texturas (también después de la tarjeta para que el clic sea del botón).
			int ex = rx - 34;
			int ey = y + CARD_HEIGHT - 17;
			boolean over = ui.hovered(ex, ey, 30, 13);
			Draw.panel(ui.g, ex, ey, 30, 13, over ? ThemeManager.highlight() : ThemeManager.mix(ThemeManager.card(), ThemeManager.accent(), 0.25F),
					over ? ThemeManager.highlight() : ThemeManager.accent());
			ui.g.drawString(ui.font, "Edit", ex + 4, ey + 3, over ? ThemeManager.onAccent() : ThemeManager.text(), false);
			if (over) ui.tooltip("Draw this pack's item and block textures");
			ui.click(ex, ey, 30, 13, (mx, my, b) -> {
				openEditor(pack);
				ui.playClick();
				return true;
			});
		}
	}

	// ------------------------------------------------------------------ editor de texturas

	/** Abre el editor de texturas con un paquete en carpeta (también lo usan las pruebas). */
	public TextureEditorPage editPack(Path folder, String name) {
		editor = new TextureEditorPage(folder, name, () -> editor = null);
		return editor;
	}

	private void openEditor(Pack pack) {
		Path location = PackFiles.location(pack.getId());
		if (location == null) return;
		String name = pack.getTitle().getString();
		if (PackFiles.isZip(location)) {
			askUnzip(location, name, folder -> editor = new TextureEditorPage(folder, name, () -> editor = null));
			return;
		}
		editor = new TextureEditorPage(location, name, () -> editor = null);
	}

	/** Un .zip no se puede cambiar tal cual: se pregunta si se descomprime y luego se sigue con la carpeta. */
	private void askUnzip(Path zip, String name, java.util.function.Consumer<Path> then) {
		pendingZip = zip;
		pendingZipName = name;
		afterUnzip = then;
		problem = "";
	}

	// ------------------------------------------------------------------ fusión

	/** Abre la fusión: eliges tu paquete y otro, y pasas cosas sueltas del otro al tuyo (también lo usan las pruebas). */
	public PackFusionPage openFusion() {
		fusion = new PackFusionPage(() -> fusion = null, pack -> {
			Path location = PackFiles.location(pack.getId());
			String name = pack.getTitle().getString();
			if (location != null) askUnzip(location, name, folder -> {
				if (fusion != null) fusion.useTarget(folder, name);
			});
		});
		return fusion;
	}

	/**
	 * Abre Merge: eliges dos o más paquetes y, en cada cosa, de cuál coger su versión; se juntan en un paquete nuevo
	 * (también lo usan las pruebas). Al cerrarlo se vuelve a leer qué paquetes están puestos (Merge pone el suyo).
	 */
	public PackMergePage openMerge() {
		merge = new PackMergePage(() -> {
			merge = null;
			loaded = false;
		});
		return merge;
	}

	@Override
	public boolean keyPressed(int key, boolean control) {
		if (editor != null) return editor.keyPressed(key, control);
		if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && pendingZip != null) {
			pendingZip = null;
			return true;
		}
		if (fusion != null) return fusion.keyPressed(key, control);
		if (effects != null) return effects.keyPressed(key, control);
		if (merge != null) return merge.keyPressed(key, control);
		if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && creating) {
			pendingZip = null;
			creating = false;
			return true;
		}
		return false;
	}

	@Override
	public void closed() {
		if (editor != null) editor.closed();
		if (fusion != null) {
			// Al salir de la pestaña se cierra del todo: el otro paquete ya no está abierto.
			fusion.closed();
			fusion = null;
		}
		if (effects != null) {
			effects.closed();
			effects = null;
		}
		if (merge != null) {
			// Lo elegido queda guardado: al volver a abrir Merge sigue como estaba.
			merge.closed();
			merge = null;
			loaded = false;
		}
	}

	@Override
	public boolean fullScreen() {
		return editor != null || fusion != null || effects != null || merge != null;
	}

	/** Un .zip no se puede editar tal cual: se pregunta si se descomprime en una carpeta (el .zip se queda). */
	private void renderUnzip(Ui ui, int x, int y, int w, int h) {
		int pw = Math.min(320, w);
		int ph = 104;
		int px = x + (w - pw) / 2;
		int py = y + (h - ph) / 2;
		Draw.bevelPanel(ui.g, px, py, pw, ph, ThemeManager.card(), ThemeManager.accent());
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(pendingZipName, pw - 20), px + 10, py + 9, ThemeManager.accent(), false);
		String[] lines = {"This pack is a .zip file. To change it, FreedomClient", "copies it to a folder next to it and uses that folder",
				"from now on. The .zip stays as a backup."};
		for (int i = 0; i < lines.length; i++) ui.g.drawString(ui.font, lines[i], px + 10, py + 26 + i * 11, ThemeManager.text(), false);
		if (!problem.isEmpty()) ui.g.drawString(ui.font, problem, px + 10, py + 62, 0xFFFF6B6B, false);
		int by = py + ph - 22;
		int left = px + pw - 10;
		left = button(ui, "Unpack it", left, by, true, true, () -> unzipAndEdit(ui.minecraft));
		button(ui, "Cancel", left - 4, by, false, true, () -> pendingZip = null);
	}

	private void unzipAndEdit(Minecraft client) {
		Path zip = pendingZip;
		try {
			Path folder = PackFiles.unzip(zip);
			String oldId = PackFiles.packId(zip);
			String newId = PackFiles.packId(folder);
			repository().reload();
			boolean wasActive = pending.contains(oldId);
			pending.replaceAll(id -> id.equals(oldId) ? newId : id);
			if (wasActive) apply(client);
			pendingZip = null;
			if (afterUnzip != null) afterUnzip.accept(folder);
			afterUnzip = null;
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not unpack {}", zip, e);
			problem = "Could not unpack it: " + e.getMessage();
		}
	}

	/** "+ New pack": nombre y resolución; se crea en la carpeta resourcepacks, se pone y se abre en el editor. */
	private void renderCreate(Ui ui, int x, int y, int w, int h) {
		int pw = Math.min(320, w);
		int ph = 112;
		int px = x + (w - pw) / 2;
		int py = y + (h - ph) / 2;
		Draw.bevelPanel(ui.g, px, py, pw, ph, ThemeManager.card(), ThemeManager.accent());
		ui.g.drawString(ui.font, "New texture pack", px + 10, py + 9, ThemeManager.accent(), false);
		ui.g.drawString(ui.font, "Name", px + 10, py + 28, ThemeManager.textMuted(), false);
		newName.render(ui, px + 60, py + 25, pw - 70, 14, "My Pack");
		ui.g.drawString(ui.font, "Resolution", px + 10, py + 50, ThemeManager.textMuted(), false);
		int cx = px + 66;
		for (int res : new int[] {16, 32, 64, 128}) {
			String label = res + "x";
			int cw = ui.font.width(label) + 10;
			boolean selected = newResolution == res;
			boolean over = ui.hovered(cx, py + 47, cw, 13);
			Draw.panel(ui.g, cx, py + 47, cw, 13, selected ? ThemeManager.accent() : over ? ThemeManager.cardHover() : ThemeManager.card(),
					selected ? ThemeManager.highlight() : ThemeManager.border());
			ui.g.drawString(ui.font, label, cx + 5, py + 50, selected ? ThemeManager.onAccent() : ThemeManager.text(), false);
			int value = res;
			ui.click(cx, py + 47, cw, 13, (mx, my, b) -> {
				newResolution = value;
				return true;
			});
			cx += cw + 4;
		}
		ui.g.drawString(ui.font, "16x is like Minecraft; more is sharper detail.", px + 10, py + 68, ThemeManager.textMuted(), false);
		if (!problem.isEmpty()) ui.g.drawString(ui.font, problem, px + 10, py + 80, 0xFFFF6B6B, false);
		int by = py + ph - 22;
		int left = px + pw - 10;
		left = button(ui, "Create", left, by, true, true, () -> createPack(ui.minecraft));
		button(ui, "Cancel", left - 4, by, false, true, () -> creating = false);
	}

	private void createPack(Minecraft client) {
		try {
			Path folder = PackFiles.create(newName.getText(), newResolution);
			repository().reload();
			String id = PackFiles.packId(folder);
			if (!pending.contains(id)) pending.add(id);
			apply(client);
			creating = false;
			editor = new TextureEditorPage(folder, folder.getFileName().toString(), () -> editor = null);
		} catch (Exception e) {
			FreedomClient.LOGGER.warn("Could not create a pack", e);
			problem = "Could not create it: " + e.getMessage();
		}
	}

	/** Flecha pixel de 9x6 hacia arriba o hacia abajo. */
	private static void arrow(Ui ui, int x, int y, boolean up, boolean enabled, Runnable action) {
		int color = !enabled ? ThemeManager.withAlpha(ThemeManager.textMuted(), 0.35F)
				: ui.hovered(x - 2, y - 2, 13, 10) ? ThemeManager.highlight() : ThemeManager.text();
		for (int row = 0; row < 5; row++) {
			int half = up ? row : 4 - row;
			ui.g.fill(x + 4 - half, y + row, x + 5 + half, y + row + 1, color);
		}
	}

	private void registerArrow(Ui ui, int x, int y, Runnable action) {
		ui.click(x - 2, y - 2, 13, 10, (mx, my, b) -> {
			action.run();
			ui.playClick();
			return true;
		});
	}

	/** Sube ({@code +1}) o baja ({@code -1}) un pack puesto: subir es ir hacia el final de la lista del juego. */
	private void move(String id, int direction) {
		int index = pending.indexOf(id);
		int target = index + direction;
		if (index < 0 || target < 0 || target >= pending.size()) return;
		pending.remove(index);
		pending.add(target, id);
	}

	private static List<String> wrap(Ui ui, String text, int width, int maxLines) {
		List<String> lines = new ArrayList<>();
		String rest = text.trim();
		while (!rest.isEmpty() && lines.size() < maxLines) {
			String line = ui.font.plainSubstrByWidth(rest, width);
			if (line.length() < rest.length()) {
				int space = line.lastIndexOf(' ');
				if (space > 0) line = line.substring(0, space);
			}
			if (line.isEmpty()) break;
			rest = rest.substring(line.length()).trim();
			if (lines.size() == maxLines - 1 && !rest.isEmpty()) {
				line = ui.font.plainSubstrByWidth(line, width - ui.font.width("..")) + "..";
			}
			lines.add(line);
		}
		return lines;
	}

	/** Icono del pack (su pack.png), cargado la primera vez; si no tiene, el de "pack desconocido". */
	private Icon icon(Pack pack) {
		return icons.computeIfAbsent(pack.getId(), id -> {
			try (PackResources resources = pack.open()) {
				IoSupplier<InputStream> supplier = resources.getRootResource("pack.png");
				if (supplier != null) {
					try (InputStream input = supplier.get()) {
						NativeImage image = NativeImage.read(input);
						Identifier texture = FreedomClient.id("pack_icon/" + Integer.toHexString(id.hashCode()));
						int width = image.getWidth();
						int height = image.getHeight();
						Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(() -> "FreedomClient pack icon " + id, image));
						return new Icon(texture, width, height);
					}
				}
			} catch (Exception e) {
				FreedomClient.LOGGER.debug("No icon for pack {}", id, e);
			}
			return new Icon(UNKNOWN_ICON, 16, 16);
		});
	}

	/** Packs puestos ahora mismo (para otras pantallas). */
	public static Collection<String> activeIds() {
		return repository().getSelectedIds();
	}
}
