package com.freedomclient.ui.menu;

import com.freedomclient.ui.Ui;

/** Contenido de una pestaña del menú, dibujado dentro del área que le da la ventana. */
public interface MenuPage {
	void render(Ui ui, int x, int y, int w, int h);

	/** Atajos de teclado de la página (por ejemplo deshacer en el editor de texturas); true si la ha usado. */
	default boolean keyPressed(int key, boolean control) {
		return false;
	}

	/** Si la página quiere toda la pantalla (sin la cabecera del menú), como el editor de texturas. */
	default boolean fullScreen() {
		return false;
	}

	/** El menú se cierra o se cambia de pestaña (para guardar lo que haya a medias). */
	default void closed() {
	}
}
