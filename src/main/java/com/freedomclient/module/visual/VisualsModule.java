package com.freedomclient.module.visual;

import com.freedomclient.module.Category;
import com.freedomclient.module.Module;
import com.freedomclient.pack.FreedomPack;
import com.freedomclient.setting.BooleanSetting;
import com.freedomclient.setting.ModeSetting;
import com.freedomclient.setting.NumberSetting;
import com.freedomclient.ui.menu.FreedomMenuScreen;
import net.minecraft.client.Minecraft;

import java.util.List;

/**
 * Visuals: cambios visuales solo para ti.
 * - Hora y clima propios (el servidor no se entera; solo cambia lo que ves).
 * - Cielo de atardecer FC (la hora fija en el atardecer).
 * - Física de objetos: los objetos tirados quedan tumbados en el suelo sin girar ni flotar.
 * - Color o efecto del brillo de encantamiento (una parte del paquete de FreedomClient por cada uno; los efectos como
 *   Blossom o Night además se mueven a su manera, ver GlintStyles).
 */
public class VisualsModule extends Module implements com.freedomclient.module.LivePreview {
	private static final List<String> GLINTS = List.of("Red", "Gold", "Sky", "Pink", "White", "Purple", "Green",
			"Blossom", "Night", "Aurora", "Frost", "Ember", "Storm", "Void", "Toxic");
	private static VisualsModule instance;

	private final ModeSetting time = add(new ModeSetting("Time", "Time of day you see. FC Sunset is the client's red sunset sky.", "Server",
			"Server", "Day", "FC Sunset", "Night", "Custom"));
	private final NumberSetting customTime = add(new NumberSetting("Custom time", "0 = sunrise, 6000 = noon, 12000 = sunset, 18000 = midnight.",
			6000, 0, 23999, 250));
	private final ModeSetting weather = add(new ModeSetting("Weather", "Weather you see.", "Server", "Server", "Clear", "Rain", "Thunder"));
	private final BooleanSetting itemPhysics = add(new BooleanSetting("Item physics", "Dropped items lie flat on the ground instead of floating and spinning.", true));
	private final ModeSetting glint = add(new ModeSetting("Glint color",
			"Color or effect of the enchantment glint. Blossom: a soft pink glow with pixel cherry blossoms falling across your gear. "
					+ "Night: a night sky with twinkling stars and shooting stars that leave a soft trail. "
					+ "Aurora: a curtain of light that never goes dark. Frost: an icy shimmer with twinkling frost and soft avalanches, and fine snow falling like rain. Ember: fire climbing up each piece. "
					+ "Storm: storm clouds circling the outline of your items, throwing lightning along it. "
					+ "Void: a purple black hole with spinning edges that pulls the glint into the center and lets it back out. "
					+ "Toxic: your gear filled with sloshing radioactive goo, bubbling and fuming. Preview them all in Packs → Enchant effects.", "Vanilla",
			"Vanilla", "Red", "Gold", "Sky", "Pink", "White", "Purple", "Green", "Blossom", "Night", "Aurora", "Frost", "Ember", "Storm", "Void", "Toxic"));

	public VisualsModule() {
		super("Visuals", "Your own time and weather, FC sunset sky, item physics and enchantment glint colors and effects.", Category.VISUAL, true);
		instance = this;
		customTime.visibleWhen(() -> time.is("Custom"));
	}

	@Override
	public boolean isVisibleInModuleList() {
		return false;
	}

	private static VisualsModule active() {
		return instance != null && instance.isEnabled() ? instance : null;
	}

	/** Hora que se ve, o la del servidor si no se cambia. */
	public static long dayTime(long server) {
		VisualsModule module = active();
		if (module == null) return server;
		long day = Math.floorDiv(server, 24000L) * 24000L;
		return switch (module.time.get()) {
			case "Day" -> day + 6000L;
			case "FC Sunset" -> day + 12600L;
			case "Night" -> day + 18000L;
			case "Custom" -> day + module.customTime.getInt();
			default -> server;
		};
	}

	/** Nivel de lluvia que se ve (0..1), o -1 para usar el del servidor. */
	public static float rainLevel() {
		VisualsModule module = active();
		if (module == null) return -1.0F;
		return switch (module.weather.get()) {
			case "Clear" -> 0.0F;
			case "Rain", "Thunder" -> 1.0F;
			default -> -1.0F;
		};
	}

	/** Nivel de tormenta que se ve (0..1), o -1 para usar el del servidor. */
	public static float thunderLevel() {
		VisualsModule module = active();
		if (module == null) return -1.0F;
		return switch (module.weather.get()) {
			case "Clear", "Rain" -> 0.0F;
			case "Thunder" -> 1.0F;
			default -> -1.0F;
		};
	}

	public static boolean itemPhysics() {
		VisualsModule module = active();
		return module != null && module.itemPhysics.get();
	}

	// --- Color o efecto del brillo de encantamiento (su textura la cambia GlintStyles al dibujar) ---

	/** Colores y efectos del brillo, cada uno con su carpeta en assets/freedomclient/textures/glint. */
	public static List<String> glintColors() {
		return GLINTS;
	}

	/** Elige el color o efecto del brillo (y enciende Visuals si estaba apagado). Se ve al momento. */
	public static void selectGlint(String style) {
		VisualsModule module = instance;
		if (module == null || !module.glint.getModes().contains(style)) return;
		module.glint.set(style);
		if (!module.isEnabled() && !style.equals("Vanilla")) module.setEnabled(true);
		com.freedomclient.config.Config.save();
	}

	/** Color del brillo que hay que poner ("Vanilla" si el módulo está apagado). */
	public static String glintColor() {
		VisualsModule module = active();
		return module == null ? "Vanilla" : module.glint.get();
	}

	@Override
	public void onTick(Minecraft client) {
		// Las partes del paquete de FreedomClient que hayan cambiado se recargan al cerrar el menú.
		if (!(client.screen instanceof FreedomMenuScreen)) FreedomPack.refresh(client);
	}

	@Override
	protected void onDisable(Minecraft client) {
		FreedomPack.refresh(client);
	}
}
