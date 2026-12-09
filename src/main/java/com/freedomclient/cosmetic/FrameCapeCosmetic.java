package com.freedomclient.cosmetic;

import com.freedomclient.FreedomClient;
import net.minecraft.core.ClientAsset;

/**
 * Capa animada por fotogramas: textures/cosmetic/&lt;nombre&gt;_0.png, _1.png... (tools/cape_frames/build.py), que se van
 * cambiando con el reloj. Cada fotograma puede durar lo suyo (por ejemplo, quieto un rato y luego un fundido rápido).
 */
public abstract class FrameCapeCosmetic extends ClientCapeCosmetic {
	private final ClientAsset.Texture[] frames;
	/** Cuándo acaba cada fotograma desde el principio de la vuelta, en milisegundos. */
	private final long[] ends;

	/**
	 * @param durations cuánto dura cada fotograma (uno por fotograma), o un solo valor si todos duran lo mismo
	 */
	protected FrameCapeCosmetic(String name, String description, String texture, int count, long... durations) {
		super(name, description, false);
		frames = new ClientAsset.Texture[count];
		ends = new long[count];
		long at = 0;
		for (int i = 0; i < count; i++) {
			String file = texture + "_" + i;
			frames[i] = new ClientAsset.ResourceTexture(FreedomClient.id("cosmetic/" + file), FreedomClient.id("textures/cosmetic/" + file + ".png"));
			at += durations.length == 1 ? durations[0] : durations[i];
			ends[i] = at;
		}
	}

	@Override
	public ClientAsset.Texture texture() {
		long now = System.currentTimeMillis() % ends[ends.length - 1];
		int low = 0;
		int high = ends.length - 1;
		while (low < high) {
			int mid = (low + high) >>> 1;
			if (ends[mid] <= now) low = mid + 1;
			else high = mid;
		}
		return frames[low];
	}
}
