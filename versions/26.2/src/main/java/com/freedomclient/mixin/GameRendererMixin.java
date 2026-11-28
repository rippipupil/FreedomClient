package com.freedomclient.mixin;

import com.freedomclient.module.visual.FovController;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Versión de 26.2 de GameRendererMixin (el campo de visión va en CameraMixin). */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
	private void freedomclient$hideHandWhileZooming(CameraRenderState camera, float partialTick, Matrix4fc projection, CallbackInfo ci) {
		// Sin mano mientras haces zoom o con la cámara libre de Freecam.
		if (FovController.shouldHideHand() || com.freedomclient.module.utility.FreecamModule.isActive()) {
			ci.cancel();
		}
	}
}
