package com.freedomclient.mixin;

import com.freedomclient.FreedomClient;
import com.freedomclient.mixin.accessor.WindowAccessor;
import com.freedomclient.module.utility.BorderlessFullscreenModule;
import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.ScreenManager;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.WindowEventHandler;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Borderless Fullscreen (ver BorderlessFullscreenModule): con el módulo activo, la pantalla completa de vanilla
 * (glfwSetWindowMonitor con el monitor, que en Windows es la exclusiva de OpenGL) se cambia por una ventana sin bordes
 * que tapa el monitor entero, con su resolución actual.
 */
@Mixin(Window.class)
public abstract class WindowMixin {
	@Shadow @Final private long handle;
	@Shadow @Final private ScreenManager screenManager;
	@Shadow @Final private WindowEventHandler eventHandler;
	@Shadow private boolean fullscreen;
	@Shadow private boolean actuallyFullscreen;
	@Shadow private int windowedX;
	@Shadow private int windowedY;
	@Shadow private int windowedWidth;
	@Shadow private int windowedHeight;
	@Shadow private int x;
	@Shadow private int y;
	@Shadow private int width;
	@Shadow private int height;

	/** Si ahora mismo la ventana está en pantalla completa sin bordes (puesta por este mixin). */
	@Unique
	private boolean freedomclient$borderless;

	/** Si la ventana sin bordes lleva el píxel de más (ver BorderlessFullscreenModule.extraPixel). */
	@Unique
	private boolean freedomclient$padded;

	/**
	 * Agranda x/y/width/height (que ya son los del monitor) un píxel por un borde que no toque otro monitor, para que
	 * ese píxel quede fuera de todas las pantallas. Devuelve el borde elegido, para el log.
	 */
	@Unique
	private String freedomclient$padOffScreen(long monitorHandle) {
		int left = x, top = y, right = x + width, bottom = y + height;
		boolean below = false, above = false, toRight = false, toLeft = false;
		PointerBuffer monitors = GLFW.glfwGetMonitors();
		if (monitors != null) {
			for (int i = 0; i < monitors.limit(); i++) {
				long other = monitors.get(i);
				GLFWVidMode mode = other == monitorHandle ? null : GLFW.glfwGetVideoMode(other);
				if (mode == null) continue;
				int[] ox = new int[1];
				int[] oy = new int[1];
				GLFW.glfwGetMonitorPos(other, ox, oy);
				int oLeft = ox[0], oTop = oy[0], oRight = oLeft + mode.width(), oBottom = oTop + mode.height();
				boolean overlapX = oLeft < right && oRight > left;
				boolean overlapY = oTop < bottom && oBottom > top;
				below |= overlapX && oTop == bottom;
				above |= overlapX && oBottom == top;
				toRight |= overlapY && oLeft == right;
				toLeft |= overlapY && oRight == left;
			}
		}
		if (!below) {
			height++;
			return "bottom";
		}
		if (!toRight) {
			width++;
			return "right";
		}
		if (!above) {
			y--;
			height++;
			return "top";
		}
		if (!toLeft) {
			x--;
			width++;
			return "left";
		}
		height++;
		return "bottom (shared with another monitor)";
	}

	@Inject(method = "setMode", at = @At("HEAD"), cancellable = true)
	private void freedomclient$borderlessFullscreen(CallbackInfo ci) {
		boolean wasBorderless = freedomclient$borderless;
		if (fullscreen && BorderlessFullscreenModule.active()) {
			Monitor monitor = screenManager.findBestMonitor((Window) (Object) this);
			// Sin monitor sigue vanilla, que avisa y vuelve a ventana.
			if (monitor != null) {
				boolean exclusive = GLFW.glfwGetWindowMonitor(handle) != 0L;
				// Como vanilla: se guarda el tamaño de la ventana para volver a él, salvo que ya estuviera a pantalla
				// completa (exclusiva o sin bordes), porque entonces x/y/width/height son los del monitor.
				if (!exclusive && !wasBorderless) {
					windowedX = x;
					windowedY = y;
					windowedWidth = width;
					windowedHeight = height;
				}
				// Primero sin bordes: al salir de la exclusiva, GLFW deja el estilo de ventana sin marco.
				GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
				if (exclusive) {
					// Se sale de la exclusiva antes de medir el monitor: así Windows vuelve a la resolución del
					// escritorio (la exclusiva puede tener otra, la de "Resolución de pantalla completa").
					GLFW.glfwSetWindowMonitor(handle, 0L, windowedX, windowedY, windowedWidth, windowedHeight, GLFW.GLFW_DONT_CARE);
				}

				long monitorHandle = monitor.getMonitor();
				int[] monitorX = {monitor.getX()};
				int[] monitorY = {monitor.getY()};
				GLFW.glfwGetMonitorPos(monitorHandle, monitorX, monitorY);
				GLFWVidMode current = GLFW.glfwGetVideoMode(monitorHandle);
				VideoMode cached = monitor.getCurrentMode();
				x = monitorX[0];
				y = monitorY[0];
				width = current != null ? current.width() : cached.getWidth();
				height = current != null ? current.height() : cached.getHeight();
				boolean padded = BorderlessFullscreenModule.extraPixel();
				String edge = padded ? freedomclient$padOffScreen(monitorHandle) : "none";
				GLFW.glfwSetWindowMonitor(handle, 0L, x, y, width, height, GLFW.GLFW_DONT_CARE);
				if (!wasBorderless || padded != freedomclient$padded) {
					FreedomClient.LOGGER.info("Borderless fullscreen: {}x{} at {},{} (extra pixel: {})", width, height, x, y, edge);
				}
				freedomclient$borderless = true;
				freedomclient$padded = padded;
				ci.cancel();
				return;
			}
		}
		if (wasBorderless) {
			// Se sale de sin bordes (a ventana, o a la exclusiva si se apagó el módulo): vuelve el marco y vanilla
			// sigue con el tamaño de ventana guardado, no con el del monitor.
			freedomclient$borderless = false;
			GLFW.glfwSetWindowAttrib(handle, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
			x = windowedX;
			y = windowedY;
			width = windowedWidth;
			height = windowedHeight;
		}
	}

	/**
	 * Al principio de cada frame: si ya está a pantalla completa pero en el modo que no toca (se activó o apagó el
	 * módulo, o el juego arrancó directamente en la exclusiva), se vuelve a poner. Es lo mismo que hace vanilla al
	 * cambiar la resolución de pantalla completa.
	 */
	@Inject(method = "updateDisplay", at = @At("HEAD"))
	private void freedomclient$followBorderlessSetting(CallbackInfo ci) {
		boolean wanted = BorderlessFullscreenModule.active();
		boolean stale = freedomclient$borderless != wanted
				|| (freedomclient$borderless && freedomclient$padded != BorderlessFullscreenModule.extraPixel());
		if (fullscreen && actuallyFullscreen && stale) {
			((WindowAccessor) (Object) this).freedomclient$setMode();
			eventHandler.resizeDisplay();
		}
	}
}
