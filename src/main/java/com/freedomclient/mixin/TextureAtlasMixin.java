package com.freedomclient.mixin;

import com.freedomclient.module.visual.GlintItemMap;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Avisa al mapa del contorno de los objetos (GlintItemMap) cada vez que se carga el atlas de objetos. */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin {
	@Inject(method = "upload", at = @At("TAIL"))
	private void freedomclient$itemAtlasUploaded(SpriteLoader.Preparations preparations, CallbackInfo ci) {
		if (((TextureAtlas) (Object) this).location().equals(TextureAtlas.LOCATION_ITEMS)) GlintItemMap.atlasUploaded(preparations);
	}
}
