package com.freedomclient.mixin;

import com.freedomclient.module.visual.CustomScreensModule;
import com.freedomclient.ui.scene.FreedomTitleScreen;
import com.freedomclient.module.utility.CrashGuardModule;
import net.minecraft.CrashReport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
	/**
	 * Sustituye el menú principal de Minecraft por el de FreedomClient. Se aplica cada vez que setScreen lee la
	 * pantalla, porque vanilla crea su menú dentro del propio setScreen cuando se cierra una pantalla sin mundo
	 * cargado; así tanto la pantalla guardada como la que se inicializa son la de FreedomClient.
	 */
	// En 26.2 la pantalla se cambia en Gui.setScreen: lo hace GuiSetScreenMixin (versions/26.2).
	//#if MC < 26.2
	@ModifyVariable(method = "setScreen", at = @At("LOAD"), argsOnly = true)
	private Screen freedomclient$replaceTitleScreen(Screen screen) {
		return CustomScreensModule.replaceTitleScreen(screen);
	}
	//#endif

	/** Crash Guard: intenta volver al menú en vez de cerrar el juego. */
	@Inject(method = "emergencySaveAndCrash", at = @At("HEAD"), cancellable = true)
	private void freedomclient$crashGuard(CrashReport report, CallbackInfo ci) {
		if (CrashGuardModule.tryRecover((Minecraft) (Object) this, report)) {
			ci.cancel();
		}
	}
}
