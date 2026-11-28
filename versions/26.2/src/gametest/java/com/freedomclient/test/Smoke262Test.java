package com.freedomclient.test;

import com.freedomclient.FreedomClient;
import com.freedomclient.hud.HudEditorScreen;
import com.freedomclient.ui.menu.FreedomMenuScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.MixinEnvironment;

/**
 * Prueba de humo de la versión de 26.2: aplica todos los mixins de golpe (los que no encuentren su método salen en el
 * log), y abre el menú principal, el menú del cliente, un mundo, el inventario, la pausa y el editor del HUD, con una
 * captura de cada uno.
 */
@SuppressWarnings("UnstableApiUsage")
public class Smoke262Test implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(client -> {
			FreedomClient.LOGGER.info("[smoke] mixin audit start");
			MixinEnvironment.getCurrentEnvironment().audit();
			FreedomClient.LOGGER.info("[smoke] mixin audit done");
		});
		context.waitTicks(40);
		context.takeScreenshot("262_title");

		context.runOnClient(client -> client.gui.setScreen(new FreedomMenuScreen()));
		context.waitTicks(20);
		context.takeScreenshot("262_menu");
		context.runOnClient(client -> client.gui.setScreen(null));

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getClientWorld().waitForChunksRender();
			context.waitTicks(60);
			context.takeScreenshot("262_world");

			context.runOnClient(client -> client.gui.setScreen(new InventoryScreen(client.player)));
			context.waitTicks(10);
			context.takeScreenshot("262_inventory");

			context.runOnClient(client -> client.gui.setScreen(new PauseScreen(true)));
			context.waitTicks(10);
			context.takeScreenshot("262_pause");

			context.runOnClient(client -> client.gui.setScreen(new HudEditorScreen(null)));
			context.waitTicks(10);
			context.takeScreenshot("262_hud_editor");
			context.runOnClient(client -> client.gui.setScreen(null));
			context.waitTicks(5);
		}
		FreedomClient.LOGGER.info("[smoke] done");
	}
}
