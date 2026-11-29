package com.freedomclient.mixin;

import com.freedomclient.module.visual.GlintStyles;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Efectos de encantamiento con estilo (Visuals): cada uno se mueve a su manera (ver GlintStyles). */
@Mixin(TextureTransform.class)
public class TextureTransformMixin {
	@Inject(method = "setupGlintTexturing", at = @At("RETURN"), cancellable = true)
	private static void freedomclient$glintStyle(float scale, CallbackInfoReturnable<Matrix4f> cir) {
		Matrix4f styled = GlintStyles.matrix(scale);
		if (styled != null) cir.setReturnValue(styled);
	}
}
