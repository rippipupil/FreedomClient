package com.freedomclient.mixin.accessor;

import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TextureAtlas.class)
public interface TextureAtlasAccessor {
	/** Ancho del atlas en píxeles: para que el brillo en píxeles caiga justo en los píxeles de los objetos (GlintStyles). */
	@Accessor("width")
	int freedomclient$width();

	@Accessor("height")
	int freedomclient$height();
}
