package com.freedomclient.mixin;

import com.freedomclient.module.visual.CustomScreensModule;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Solo en 26.2 (ver FreedomMixinPlugin): la pantalla abierta la cambia Gui.setScreen, no Minecraft.setScreen. Pone el
 * menú principal de FreedomClient en vez del de Minecraft, como MinecraftMixin en 1.21.11.
 */
@Mixin(Gui.class)
public class GuiSetScreenMixin {
	@ModifyVariable(method = "setScreen", at = @At("LOAD"), argsOnly = true)
	private Screen freedomclient$replaceTitleScreen(Screen screen) {
		return CustomScreensModule.replaceTitleScreen(screen);
	}
}
