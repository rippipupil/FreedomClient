package com.freedomclient.module.utility;

import com.freedomclient.module.Category;
import com.freedomclient.module.Module;
import com.freedomclient.setting.BooleanSetting;

import java.util.Locale;

/**
 * Borderless Fullscreen: en Windows, la pantalla completa (F11 o la opción de vídeo) pasa a ser una ventana sin
 * bordes del tamaño del monitor en vez de la pantalla completa exclusiva de OpenGL.
 *
 * <p>La exclusiva se salta el compositor de Windows (DWM): los programas que graban la pantalla con
 * Windows.Graphics.Capture (Spectre, OBS en "Captura de pantalla", la Xbox Game Bar...) dejan de recibir imagen nueva
 * y el clip sale con el escritorio, y el cursor que dibuja el compositor (el que se usa mientras algo graba la
 * pantalla) no se ve en los menús. Sin bordes, el juego pasa por el compositor como cualquier ventana: se graba, el
 * ratón se ve y Alt+Tab es instantáneo. La ventana mide un píxel más que el monitor (ver {@link #extraPixel()}).
 *
 * <p>Lo hace {@code WindowMixin}; aquí solo está el interruptor. Se puede cambiar con el juego en pantalla completa.
 */
public class BorderlessFullscreenModule extends Module {
	private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows");
	private static BorderlessFullscreenModule instance;

	/**
	 * Una ventana justo del tamaño del monitor no basta: el driver de NVIDIA (OpenGL) la trata como pantalla completa
	 * exclusiva y la saca del compositor igual que F11 de vanilla. Un píxel de más (fuera de la pantalla) lo evita.
	 */
	private final BooleanSetting extraPixel = add(new BooleanSetting("Recorder fix",
			"Makes the window one pixel bigger than the screen (the extra pixel stays off-screen). Without it, NVIDIA drivers "
					+ "treat the window as exclusive fullscreen: clips record the desktop and the mouse vanishes in menus.",
			true));

	public BorderlessFullscreenModule() {
		super("Borderless Fullscreen",
				"Fullscreen (F11) uses a borderless window that covers the screen, so clip recorders (Spectre, OBS, Game Bar) "
						+ "capture the game, the mouse shows in menus and Alt+Tab is instant.",
				Category.UTILITY, true);
		instance = this;
	}

	/** Si la pantalla completa debe ser sin bordes ahora mismo (solo en Windows, que es donde hace falta). */
	public static boolean active() {
		return WINDOWS && (instance == null || instance.isEnabled());
	}

	/** Si la ventana sin bordes lleva un píxel de más para que el driver no la pase a exclusiva. */
	public static boolean extraPixel() {
		return instance == null || instance.extraPixel.get();
	}

	@Override
	public boolean isVisibleInModuleList() {
		return false;
	}
}
