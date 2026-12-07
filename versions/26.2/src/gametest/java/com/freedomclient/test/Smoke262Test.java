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

		// Editor de texturas: paquete nuevo a 32x con la espada de diamante pintada.
		context.runOnClient(client -> {
			FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			client.gui.setScreen(menu);
			try {
				java.nio.file.Path folder = com.freedomclient.pack.PackFiles.create("CI Pack", 32);
				client.getResourcePackRepository().reload();
				var editor = menu.packsPage().editPack(folder, "CI Pack");
				editor.open(net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png"));
				for (int i = 0; i < 12; i++) editor.drawPixel(10 + i, 21 - i, 0xFFFF7EB6);
			} catch (java.io.IOException e) {
				throw new RuntimeException(e);
			}
		});
		context.waitTicks(10);
		context.takeScreenshot("262_texture_editor");
		context.runOnClient(client -> client.gui.setScreen(null));

		// Fusión: del paquete de Minecraft al "CI Pack" (32x), con la espada pintada a la vista y un pico pasado.
		context.runOnClient(client -> {
			FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			client.gui.setScreen(menu);
			java.nio.file.Path folder = client.getResourcePackDirectory().resolve("CI Pack");
			var fusion = menu.packsPage().openFusion();
			fusion.useTarget(folder, "CI Pack");
			if (!fusion.chooseSource("vanilla")) throw new IllegalStateException("could not open the Minecraft pack in Fusion");
			FreedomClient.LOGGER.info("[fusion] vanilla: {} files at {}x", fusion.entryCount(), fusion.sourceResolution());
			fusion.show("diamond", net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png"));
			if (fusion.add(net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_pickaxe.png")) != 1) {
				throw new IllegalStateException("the diamond pickaxe is not in the Minecraft pack");
			}
			java.nio.file.Path file = folder.resolve("assets/minecraft/textures/item/diamond_pickaxe.png");
			try (var input = java.nio.file.Files.newInputStream(file)) {
				int[] size = com.freedomclient.pack.PackFiles.pngSize(input);
				FreedomClient.LOGGER.info("[fusion] added {} {}x{}", file.getFileName(), size[0], size[1]);
				if (size[0] != 32) throw new IllegalStateException("the pickaxe was added at " + size[0] + "px instead of 32");
			} catch (java.io.IOException e) {
				throw new RuntimeException("the pickaxe was not added to the pack", e);
			}
		});
		context.waitTicks(10);
		context.takeScreenshot("262_fusion");
		context.runOnClient(client -> client.gui.setScreen(null));

		// Merge: el "CI Pack" con Programmer Art en un paquete nuevo (el pico sale solo del CI Pack, la espada a mano de
		// Programmer Art), y queda puesto.
		com.freedomclient.ui.menu.PackMergePage[] merge = new com.freedomclient.ui.menu.PackMergePage[1];
		context.runOnClient(client -> {
			FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			client.gui.setScreen(menu);
			client.getResourcePackRepository().reload();
			merge[0] = menu.packsPage().openMerge();
			merge[0].addPack("file/CI Pack");
			merge[0].addPack("programmer_art");
			int count = merge[0].next();
			FreedomClient.LOGGER.info("[merge] {} things between both packs", count);
			if (count <= 0) throw new IllegalStateException("Merge found nothing in the packs");
			merge[0].choose(net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png"), "programmer_art");
			merge[0].show("diamond", net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png"));
		});
		context.waitTicks(8);
		context.takeScreenshot("262_merge_grid");
		context.runOnClient(client -> merge[0].openWindow(net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_pickaxe.png")));
		context.waitTicks(6);
		context.takeScreenshot("262_merge_window");
		context.runOnClient(client -> {
			merge[0].closeWindow();
			merge[0].setName("CI Merged");
			merge[0].merge();
		});
		context.waitFor(client -> !merge[0].isMerging(), 20 * 60);
		context.waitTicks(5);
		context.waitFor(client -> client.gui.overlay() == null, 20 * 120);
		context.waitTicks(10);
		context.takeScreenshot("262_merge_done");
		context.runOnClient(client -> {
			java.nio.file.Path out = merge[0].output();
			if (out == null) throw new IllegalStateException("Merge did not write the pack");
			for (String[] check : new String[][] {{"diamond_pickaxe", "32"}, {"diamond_sword", "16"}}) {
				java.nio.file.Path file = out.resolve("assets/minecraft/textures/item/" + check[0] + ".png");
				try (var input = java.nio.file.Files.newInputStream(file)) {
					int[] size = com.freedomclient.pack.PackFiles.pngSize(input);
					FreedomClient.LOGGER.info("[merge] {} {}px", check[0], size[0]);
					if (size[0] != Integer.parseInt(check[1])) throw new IllegalStateException(check[0] + " is " + size[0] + "px instead of " + check[1]);
				} catch (java.io.IOException e) {
					throw new RuntimeException(check[0] + " is not in the merged pack", e);
				}
			}
			String id = com.freedomclient.pack.PackFiles.packId(out);
			if (!client.getResourcePackRepository().getSelectedIds().contains(id)) throw new IllegalStateException("the merged pack was not turned on");
			// Se quita para que lo que viene después se vea con las texturas de siempre.
			java.util.List<String> ids = new java.util.ArrayList<>(client.getResourcePackRepository().getSelectedIds());
			ids.remove(id);
			client.getResourcePackRepository().setSelected(ids);
			client.options.updateResourcePacks(client.getResourcePackRepository());
		});
		context.runOnClient(client -> client.gui.setScreen(null));
		context.waitTicks(5);
		context.waitFor(client -> client.gui.overlay() == null, 20 * 120);

		// Efectos de encantamiento sin mundo: la espada y la armadura en grande con el efecto probado.
		context.runOnClient(client -> {
			FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			client.gui.setScreen(menu);
			menu.packsPage().openEffects().tryStyle("Blossom");
		});
		context.waitTicks(10);
		context.takeScreenshot("262_effects_no_world");
		context.runOnClient(client -> client.gui.setScreen(null));

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			context.waitTicks(120);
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

			// Efectos de encantamiento de Visuals con una espada y un peto encantados.
			world.getServer().runCommand("item replace entity @a weapon.mainhand with diamond_sword[enchantments={sharpness:5}]");
			world.getServer().runCommand("item replace entity @a armor.chest with diamond_chestplate[enchantments={protection:4}]");
			world.getServer().runCommand("item replace entity @a armor.head with netherite_helmet[enchantments={protection:4}]");
			world.getServer().runCommand("item replace entity @a armor.legs with netherite_leggings[enchantments={protection:4}]");
			world.getServer().runCommand("item replace entity @a armor.feet with netherite_boots[enchantments={protection:4}]");
			for (String style : new String[] {"Blossom", "Night", "Aurora", "Frost", "Ember", "Storm", "Void", "Toxic"}) {
				context.runOnClient(client -> {
					var visuals = FreedomClient.getModuleManager().get(com.freedomclient.module.visual.VisualsModule.class);
					for (var setting : visuals.getSettings()) {
						if (setting instanceof com.freedomclient.setting.ModeSetting mode && mode.getName().equals("Glint color")) mode.set(style);
					}
				});
				context.waitTicks(3);
				context.waitFor(client -> client.gui.overlay() == null, 20 * 60);
				context.waitTicks(20);
				context.takeScreenshot("262_glint_" + style.toLowerCase(java.util.Locale.ROOT) + "_hand");
				context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
				context.waitTicks(10);
				context.takeScreenshot("262_glint_" + style.toLowerCase(java.util.Locale.ROOT) + "_armor");
				context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
				if (style.equals("Blossom") || style.equals("Frost") || style.equals("Night") || style.equals("Void") || style.equals("Toxic")) {
					// De cerca: las flores, los copos, las estrellas, el agujero negro o el líquido por la espada y la armadura.
					String name = style.toLowerCase(java.util.Locale.ROOT);
					context.runOnClient(client -> client.gui.setScreen(new BigItemScreen(client.player.getMainHandItem())));
					for (int i = 0; i < 6; i++) {
						context.waitTicks(12);
						context.takeScreenshot("262_glint_" + name + "_item_" + i);
					}
					context.runOnClient(client -> {
						FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
						client.gui.setScreen(menu);
						menu.packsPage().openEffects();
					});
					for (int i = 0; i < 4; i++) {
						context.waitTicks(20);
						context.takeScreenshot("262_glint_" + name + "_armor_" + i);
					}
					context.runOnClient(client -> client.gui.setScreen(null));
				}
				if (style.equals("Storm")) {
					// De cerca, en un objeto: la espada en grande durante 3,6 s para pillar algún rayo por el contorno.
					context.runOnClient(client -> client.gui.setScreen(new BigItemScreen(client.player.getMainHandItem())));
					for (int i = 0; i < 12; i++) {
						context.waitTicks(6);
						context.takeScreenshot("262_glint_storm_item_" + i);
					}
					// La armadura en grande durante 10,8 s, para pillar una de sus descargas (cada 7 a 10 s).
					context.runOnClient(client -> {
						FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
						client.gui.setScreen(menu);
						menu.packsPage().openEffects();
					});
					for (int i = 0; i < 12; i++) {
						context.waitTicks(18);
						context.takeScreenshot("262_glint_storm_armor_" + i);
					}
					context.runOnClient(client -> client.gui.setScreen(null));
				}
			}

			// Efectos de encantamiento con tu jugador: elegido Storm y probando Night.
			context.runOnClient(client -> {
				FreedomMenuScreen menu = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
				client.gui.setScreen(menu);
				menu.packsPage().openEffects().tryStyle("Night");
			});
			context.waitTicks(12);
			context.takeScreenshot("262_effects");
			context.runOnClient(client -> client.gui.setScreen(null));
		}
		FreedomClient.LOGGER.info("[smoke] done");
	}

	/** Un objeto en grande en el centro de la pantalla, para ver de cerca su brillo. */
	private static final class BigItemScreen extends net.minecraft.client.gui.screens.Screen {
		private final net.minecraft.world.item.ItemStack stack;

		BigItemScreen(net.minecraft.world.item.ItemStack stack) {
			super(net.minecraft.network.chat.Component.literal("Item"));
			this.stack = stack;
		}

		@Override
		public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			graphics.fill(0, 0, width, height, 0xFF1E2028);
			float scale = Math.min(width, height) / 16.0F * 0.8F;
			graphics.pose().pushMatrix();
			graphics.pose().translate(width / 2.0F - 8.0F * scale, height / 2.0F - 8.0F * scale);
			graphics.pose().scale(scale, scale);
			graphics.item(stack, 0, 0);
			graphics.pose().popMatrix();
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
