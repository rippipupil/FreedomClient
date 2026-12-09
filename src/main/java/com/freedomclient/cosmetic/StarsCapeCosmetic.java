package com.freedomclient.cosmetic;

/**
 * Stars Cape: estrellas moradas de trama sobre humo oscuro (de una imagen, tools/cape_frames/stars_source.png). Cada
 * estrella se ilumina muy despacio a su ritmo hacia un morado más claro, con un resplandor suave, y la imagen se mueve
 * un poco en círculo.
 */
public class StarsCapeCosmetic extends FrameCapeCosmetic {
	public StarsCapeCosmetic() {
		super("Stars Cape", "Animated cape: purple halftone stars over dark smoke, each one softly twinkling to a lighter purple at its own pace.",
				"cape_stars", 32, 140L);
	}
}
