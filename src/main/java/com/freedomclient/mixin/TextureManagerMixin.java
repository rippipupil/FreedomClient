package com.freedomclient.mixin;

import com.freedomclient.module.visual.GlintStyles;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Brillo de encantamiento (ver GlintStyles): cuando el juego pide la textura del brillo de Minecraft para dibujarlo, se
 * le da la del color o efecto elegido. Así se cambia al momento, sin recargar los recursos, y la página de efectos
 * puede enseñar cada uno al pasar el ratón.
 */
@Mixin(TextureManager.class)
public abstract class TextureManagerMixin {
	@Shadow
	public abstract AbstractTexture getTexture(Identifier id);

	@Inject(method = "getTexture", at = @At("HEAD"), cancellable = true)
	private void freedomclient$glintStyle(Identifier id, CallbackInfoReturnable<AbstractTexture> cir) {
		Identifier styled = GlintStyles.redirect(id);
		if (styled != null) cir.setReturnValue(getTexture(styled));
	}
}
