package com.freedomclient.mixin.accessor;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Window.class)
public interface WindowAccessor {
	/** Vuelve a poner la ventana en el modo que toca (pantalla completa o ventana); ver WindowMixin. */
	@Invoker("setMode")
	void freedomclient$setMode();
}
