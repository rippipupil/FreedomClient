package com.freedomclient.test;

import com.freedomclient.FreedomClient;
import com.freedomclient.hud.HudEditorScreen;
import com.freedomclient.hud.HudModule;
import com.freedomclient.module.Module;
import com.freedomclient.module.pvp.AttackIndicatorModule;
import com.freedomclient.module.pvp.BetterCrosshairModule;
import com.freedomclient.module.pvp.HitSoundsModule;
import com.freedomclient.cosmetic.HaloCosmetic;
import com.freedomclient.cosmetic.PetBehavior;
import com.freedomclient.module.visual.CustomScreensModule;
import com.freedomclient.module.visual.HitParticlesModule;
import com.freedomclient.module.visual.VisualsModule;
import com.freedomclient.module.visual.ZoomModule;
import com.freedomclient.setting.ModeSetting;
import com.freedomclient.setting.Setting;
import com.freedomclient.ui.menu.FreedomMenuScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import com.freedomclient.ui.scene.CrashGuardScreen;
import com.freedomclient.module.utility.CrashGuardModule;
import net.minecraft.CrashReport;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.Locale;

/** Abre un mundo, prepara el jugador y guarda capturas del HUD, su editor y el menú en cada pestaña. */
@SuppressWarnings("UnstableApiUsage")
public class MenuScreenshotTest implements FabricClientGameTest {
	private static final String[] SETUP_COMMANDS = {
			"gamemode survival @a",
			"time set noon",
			"weather clear",
			"item replace entity @a armor.head with diamond_helmet",
			"item replace entity @a armor.chest with diamond_chestplate[damage=500]",
			"item replace entity @a armor.legs with iron_leggings",
			"item replace entity @a armor.feet with golden_boots",
			"item replace entity @a weapon.mainhand with diamond_sword[damage=1500]",
			"item replace entity @a weapon.offhand with cooked_beef 16",
			"give @a ender_pearl 16",
			"give @a golden_apple 12",
			"give @a totem_of_undying 2",
			"give @a splash_potion 5",
			"give @a arrow 64",
			"give @a cobblestone 64",
			"scoreboard objectives add fc dummy \"FreedomClient\"",
			"scoreboard objectives setdisplay sidebar fc",
			"scoreboard players set Kills fc 12",
			"scoreboard players set Deaths fc 2",
			"scoreboard players set Streak fc 5",
			"effect give @a speed 120 1",
			"effect give @a strength 8 0",
			"effect give @a fire_resistance 300 0",
			// Un montículo de hierba a un lado para ver Better Grass.
			"execute at @p run fill ~4 ~ ~5 ~7 ~1 ~8 grass_block",
			// Un cofre a la vista y otro detrás del montículo para Entity Culling.
			"execute at @p run setblock ~-3 ~ ~4 chest",
			"execute at @p run setblock ~6 ~ ~10 chest",
			// Objetos tirados (física de objetos de Visuals) y un soporte de armadura para las plumas de Hit Particles.
			"execute at @p run summon item ~-1 ~ ~3 {Item:{id:\"minecraft:diamond_sword\",count:1}}",
			"execute at @p run summon item ~1 ~ ~3 {Item:{id:\"minecraft:golden_apple\",count:1}}",
			"execute at @p run summon armor_stand ~2 ~ ~4 {NoGravity:1b}",
	};

	/** El módulo registrado de esa clase exacta. */
	private static Module cosmetic(Class<?> type) {
		for (Module module : FreedomClient.getModuleManager().getModules()) {
			if (module.getClass() == type) return module;
		}
		throw new IllegalArgumentException(type.getName());
	}

	/** Activa esos cosméticos, pone la cámara, espera un poco, hace la captura y los vuelve a apagar. */
	/**
	 * Void Keys: dónde acaban la mano derecha, el pie derecho y una tecla con la pose de prueba, calculado como lo
	 * dibuja el juego y como lo calcula el diseño (en píxeles del modelo, con los pies en el origen y el mundo sin
	 * girar). Si coinciden, cada parte va hacia donde debe y el aro no se mueve con el cuerpo.
	 */
	private static void checkVoidKeysChain(net.minecraft.client.Minecraft client, float bodyRot) {
		com.freedomclient.cosmetic.vox.VoidKeysMotion.Pose test = com.freedomclient.cosmetic.vox.VoidKeysCosmetic.testPose;
		net.minecraft.client.model.player.PlayerModel model = (net.minecraft.client.model.player.PlayerModel)
				((net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?, ?>) client.getEntityRenderDispatcher().getRenderer(client.player)).getModel();
		com.freedomclient.cosmetic.vox.VoidKeysCosmetic.applyPose(model, new com.freedomclient.cosmetic.vox.VoidKeysCosmetic.Frame(test, 0, false, 0));
		// Lo que hace el juego hasta el espacio del modelo.
		java.util.function.Supplier<com.mojang.blaze3d.vertex.PoseStack> root = () -> {
			com.mojang.blaze3d.vertex.PoseStack ps = new com.mojang.blaze3d.vertex.PoseStack();
			ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F - bodyRot));
			com.freedomclient.cosmetic.vox.VoidKeysCosmetic.floatTransform(test, ps);
			ps.scale(-1.0F, -1.0F, 1.0F);
			ps.scale(0.9375F, 0.9375F, 0.9375F);
			ps.translate(0.0F, -1.501F, 0.0F);
			return ps;
		};
		float px = 16.0F / 0.9375F;
		com.mojang.blaze3d.vertex.PoseStack ps = root.get();
		model.rightArm.translateAndRotate(ps);
		org.joml.Vector3f hand = ps.last().pose().transformPosition(new org.joml.Vector3f(-1.0F / 16.0F, 10.0F / 16.0F, 0.0F)).mul(px);
		ps = root.get();
		model.rightLeg.translateAndRotate(ps);
		org.joml.Vector3f foot = ps.last().pose().transformPosition(new org.joml.Vector3f(0.0F, 12.0F / 16.0F, 0.0F)).mul(px);
		ps = root.get();
		com.freedomclient.cosmetic.vox.VoidKeysCosmetic.ringFrame(test, bodyRot, ps);
		double[] kp = new double[3];
		com.freedomclient.cosmetic.vox.VoidKeysMotion.keyPose(com.freedomclient.cosmetic.vox.VoidKeysMotion.keyAngle(3), 0, kp);
		ps.mulPose(com.mojang.math.Axis.YP.rotation((float) kp[0]));
		ps.translate(0.0F, (float) kp[1] / 16.0F, 0.0F);
		ps.mulPose(com.mojang.math.Axis.XP.rotation((float) kp[2]));
		ps.translate(0.0F, 0.0F, (float) com.freedomclient.cosmetic.vox.VoidKeysMotion.INNER / 16.0F);
		org.joml.Vector3f key = ps.last().pose().transformPosition(new org.joml.Vector3f()).mul(px);
		// Lo que dice el diseño (y hacia arriba; el mundo es el diseño girado -bodyRot, y el aro no gira).
		org.joml.Matrix4f body = new org.joml.Matrix4f().rotateY((float) Math.toRadians(-bodyRot)).translate(0, (float) (16 + test.lift), 0)
				.rotateY((float) test.yaw).rotateX((float) test.pitch).rotateZ((float) test.roll).translate(0, -16, 0);
		org.joml.Vector3f wantHand = new org.joml.Matrix4f(body).translate(-5, 22, 0).rotateX((float) test.rArmX).rotateZ((float) test.rArmZ)
				.transformPosition(new org.joml.Vector3f(-1, -10, 0));
		org.joml.Vector3f wantFoot = new org.joml.Matrix4f(body).translate(-1.9F, 12, 0).rotateX((float) test.rLegX).rotateZ((float) test.rLegZ)
				.transformPosition(new org.joml.Vector3f(0, -12, 0));
		org.joml.Vector3f wantKey = new org.joml.Matrix4f().translate(0, (float) kp[1], 0).rotateY((float) kp[0]).rotateX((float) kp[2])
				.translate(0, 0, (float) com.freedomclient.cosmetic.vox.VoidKeysMotion.INNER).transformPosition(new org.joml.Vector3f());
		FreedomClient.LOGGER.info("[voidkeys] check bodyRot {}: hand {} want {} (off {}), foot {} want {} (off {}), key {} want {} (off {})", bodyRot,
				hand, wantHand, hand.distance(wantHand), foot, wantFoot, foot.distance(wantFoot), key, wantKey, key.distance(wantKey));
	}

	/** La letra de prueba del diseño de NeoLyrics (neolyrics_estilos.html). */
	private static final String NEO_LRC = String.join("\n", "[00:04.00] Bajo un cielo de cubos guardo tu canción",
			"[00:09.20] cada bloque que pongo late con tu voz", "[00:14.40] y cuando cae la noche", "[00:18.30] la luna se enciende",
			"[00:22.20] escribo tu nombre en las estrellas", "[00:27.60] y brillan para ti", "[00:32.00] ");

	/** Pone un ajuste de NeoLyrics (de modo o de sí/no) y la letra de prueba en el segundo {@code time}. */
	private static void neo(ClientGameTestContext context, String shot, double time, String... settings) {
		context.runOnClient(client -> {
			Module neo = FreedomClient.getModuleManager().get(com.freedomclient.module.visual.NeoLyricsModule.class);
			for (int i = 0; i + 1 < settings.length; i += 2) {
				for (Setting<?> setting : neo.getSettings()) {
					if (!setting.getName().equals(settings[i])) continue;
					if (setting instanceof ModeSetting mode) mode.set(settings[i + 1]);
					if (setting instanceof com.freedomclient.setting.BooleanSetting flag) flag.set(Boolean.parseBoolean(settings[i + 1]));
				}
			}
			com.freedomclient.module.visual.NeoLyricsModule.forceForTest(NEO_LRC, time, "Cielo de cubos", "Demo FreedomPlayer");
		});
		context.waitTicks(4);
		context.takeScreenshot("neolyrics_" + shot);
	}

	/**
	 * Pestaña Music (FreedomPlayer): vincular de verdad (descarga Syncthing oficial, lo comprueba, lo arranca y enseña el
	 * QR) y luego una biblioteca de prueba como la que llega del móvil (canciones, una playlist y notas).
	 */
	private static void musicTab(ClientGameTestContext context) {
		var sync = com.freedomclient.freedomplayer.FreedomPlayerHub.sync();
		FreedomMenuScreen[] menu = new FreedomMenuScreen[1];
		context.setScreen(() -> {
			menu[0] = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.MUSIC);
			return menu[0];
		});
		context.waitTicks(2);
		context.runOnClient(client -> menu[0].musicPage().openLinking());
		for (int i = 0; i < 120 && sync.phase() != com.freedomclient.freedomplayer.FreedomSync.Phase.WAITING
				&& sync.phase() != com.freedomclient.freedomplayer.FreedomSync.Phase.FAILED; i++) {
			context.waitTicks(20);
		}
		FreedomClient.LOGGER.info("[freedomplayer] link phase {} error {} id {}", sync.phase(), sync.error(), sync.myId());
		context.waitTicks(4);
		context.takeScreenshot("music_link");

		// Lo que llegaría del móvil: su JSON en la carpeta de la biblioteca y el audio en la de música.
		context.runOnClient(client -> {
			try {
				java.nio.file.Path root = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("freedomclient/freedomplayer");
				java.nio.file.Files.createDirectories(root.resolve("musica"));
				java.nio.file.Files.createDirectories(root.resolve("biblioteca"));
				String[][] songs = {{"yt:a1", "Midnight Blocks", "Ghostline", "4282068879", "9"}, {"yt:a2", "Sakura Drop", "Pink Ghost", "4294930350", "7"},
						{"yt:a3", "Neon Alley Run", "Valence", "4282373119", "10"}, {"yt:a4", "Creeper Lullaby", "Ghostline", "4286193493", ""},
						{"yt:a5", "Diamonds in the Light", "Aurora Pixel", "4294949951", "6"}};
				StringBuilder json = new StringBuilder("{\"formato\":1,\"dispositivo\":\"MOVIL-PRUEBA\",\"exportado\":1,\"canciones\":[");
				StringBuilder notes = new StringBuilder();
				for (int i = 0; i < songs.length; i++) {
					String file = songs[i][0].replace(':', '_') + ".m4a";
					java.nio.file.Files.write(root.resolve("musica").resolve(file), new byte[64]);
					if (i > 0) json.append(',');
					json.append("{\"id\":\"").append(songs[i][0]).append("\",\"titulo\":\"").append(songs[i][1]).append("\",\"artista\":\"")
							.append(songs[i][2]).append("\",\"duracion\":200,\"color\":").append(songs[i][3]).append(",\"anadida\":").append(i)
							.append(",\"audio\":\"").append(file).append("\",\"cambio\":1}");
					if (!songs[i][4].isEmpty()) {
						if (notes.length() > 0) notes.append(',');
						notes.append("{\"cancion\":\"").append(songs[i][0]).append("\",\"nota\":").append(songs[i][4]).append(",\"cambio\":1}");
					}
				}
				json.append("],\"notas\":[").append(notes).append("],\"playlists\":[{\"id\":\"p1\",\"nombre\":\"Para jugar\",\"canciones\":[\"yt:a3\",\"yt:a1\",\"yt:a5\"],\"color\":4286193493,\"cambio\":1}],")
						.append("\"rankings\":[{\"id\":\"r1\",\"nombre\":\"Top del verano\",\"canciones\":[\"yt:a3\",\"yt:a2\",\"yt:a1\",\"yt:a4\"],\"cambio\":1}],")
						.append("\"escuchas\":[],\"borradas\":[],\"playlistsBorradas\":[],\"rankingsBorrados\":[]}");
				java.nio.file.Files.writeString(root.resolve("biblioteca").resolve("biblioteca-MOVIL-PRUEBA.json"), json.toString());
				com.freedomclient.freedomplayer.FreedomPlayerHub.library().exchange();
				FreedomClient.LOGGER.info("[freedomplayer] library {} songs, {} playlists, {} rankings",
						com.freedomclient.freedomplayer.FreedomPlayerHub.library().data().songs().size(),
						com.freedomclient.freedomplayer.FreedomPlayerHub.library().data().playlists().size(),
						com.freedomclient.freedomplayer.FreedomPlayerHub.library().data().rankings().size());
			} catch (Exception e) {
				FreedomClient.LOGGER.error("[freedomplayer] test library failed", e);
			}
			sync.stopLinking();
			menu[0].musicPage().showSongs();
		});
		context.waitTicks(6);
		context.takeScreenshot("music_songs");
		context.runOnClient(client -> menu[0].musicPage().openFirstPlaylist());
		context.waitTicks(6);
		context.takeScreenshot("music_playlist");
		context.runOnClient(client -> menu[0].musicPage().showKeys());
		context.waitTicks(6);
		context.takeScreenshot("music_keys");
		context.runOnClient(client -> FreedomClient.LOGGER.info("[freedomplayer] lyrics test {}",
				com.freedomclient.freedomplayer.FreedomPlayerHub.lrclib().synced("yt:test", "Yellow", "Coldplay", null, 269) != null));
	}

	/** Editor de texturas: un paquete nuevo a 32x, la espada de diamante con unos píxeles pintados, guardada en el paquete. */
	private static void textureEditor(ClientGameTestContext context) {
		FreedomMenuScreen[] menu = new FreedomMenuScreen[1];
		java.nio.file.Path[] folder = new java.nio.file.Path[1];
		com.freedomclient.ui.menu.TextureEditorPage[] editors = new com.freedomclient.ui.menu.TextureEditorPage[1];
		context.setScreen(() -> {
			menu[0] = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			return menu[0];
		});
		context.waitTicks(4);
		context.takeScreenshot("packs_tab");
		context.runOnClient(client -> {
			try {
				folder[0] = com.freedomclient.pack.PackFiles.create("CI Pack", 32);
			} catch (java.io.IOException e) {
				throw new RuntimeException(e);
			}
			client.getResourcePackRepository().reload();
			editors[0] = menu[0].packsPage().editPack(folder[0], "CI Pack");
			editors[0].open(net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png"));
			for (int i = 0; i < 12; i++) editors[0].drawPixel(10 + i, 21 - i, 0xFFFF7EB6);
		});
		context.waitTicks(6);
		context.takeScreenshot("texture_editor");
		context.runOnClient(client -> {
			editors[0].open(net.minecraft.resources.Identifier.withDefaultNamespace("textures/block/grass_block_side.png"));
		});
		context.waitTicks(6);
		context.takeScreenshot("texture_editor_block");
		// Una textura mucho más grande que el lienzo (512x512) tiene que caber entera, y luego con zoom.
		context.runOnClient(client -> {
			java.nio.file.Path big = folder[0].resolve("assets/minecraft/textures/item/iron_sword.png");
			try (com.mojang.blaze3d.platform.NativeImage image = new com.mojang.blaze3d.platform.NativeImage(512, 512, true)) {
				for (int py = 0; py < 512; py++) {
					for (int px = 0; px < 512; px++) {
						boolean blade = Math.abs((px - py)) < 40 && px > 60 && px < 470;
						boolean ring = Math.abs(Math.hypot(px - 256, py - 256) - 180) < 6;
						int argb = blade ? 0xFF000000 | ((px * 255 / 512) << 16) | 0x60B0 : ring ? 0xFFFF7EB6 : 0;
						image.setPixel(px, py, argb);
					}
				}
				java.nio.file.Files.createDirectories(big.getParent());
				image.writeToFile(big);
			} catch (java.io.IOException e) {
				throw new RuntimeException(e);
			}
			editors[0].open(net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/iron_sword.png"));
		});
		context.waitTicks(6);
		context.takeScreenshot("texture_editor_big");
		context.runOnClient(client -> editors[0].zoomIn(3));
		context.waitTicks(6);
		context.takeScreenshot("texture_editor_big_zoom");
		context.runOnClient(client -> {
			// Lo pintado en la espada se guardó al cambiar a otra textura: el archivo tiene que estar en el paquete a 32x.
			java.nio.file.Path sword = folder[0].resolve("assets/minecraft/textures/item/diamond_sword.png");
			try (var input = java.nio.file.Files.newInputStream(sword)) {
				int[] size = com.freedomclient.pack.PackFiles.pngSize(input);
				FreedomClient.LOGGER.info("[texture-editor] saved {} {}x{}", sword.getFileName(), size[0], size[1]);
				if (size[0] != 32) throw new IllegalStateException("the sword was saved at " + size[0] + "px instead of 32");
			} catch (java.io.IOException e) {
				throw new RuntimeException("the edited sword was not saved in the pack", e);
			}
		});
		context.setScreen(() -> null);
		fusion(context, folder[0]);
		merge(context);
	}

	/**
	 * Merge: junta el "CI Pack" (32x) con Programmer Art en un paquete nuevo. Lo que no se elige sale del de arriba que
	 * lo tenga (el pico del CI Pack, a 32), la espada se coge a mano de Programmer Art (16) y la manzana dorada se deja
	 * en Vanilla (no se copia). El paquete nuevo tiene que quedar puesto.
	 */
	private static void merge(ClientGameTestContext context) {
		FreedomMenuScreen[] menu = new FreedomMenuScreen[1];
		com.freedomclient.ui.menu.PackMergePage[] merge = new com.freedomclient.ui.menu.PackMergePage[1];
		net.minecraft.resources.Identifier sword = net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png");
		net.minecraft.resources.Identifier pickaxe = net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_pickaxe.png");
		net.minecraft.resources.Identifier apple = net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/golden_apple.png");
		context.setScreen(() -> {
			menu[0] = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			return menu[0];
		});
		context.waitTicks(3);
		context.runOnClient(client -> {
			client.getResourcePackRepository().reload();
			merge[0] = menu[0].packsPage().openMerge();
		});
		context.waitTicks(4);
		context.takeScreenshot("merge_pick");
		context.runOnClient(client -> {
			merge[0].addPack("file/CI Pack");
			merge[0].addPack("programmer_art");
		});
		context.waitTicks(4);
		context.takeScreenshot("merge_order");
		context.runOnClient(client -> {
			int count = merge[0].next();
			FreedomClient.LOGGER.info("[merge] {} things between both packs", count);
			if (count <= 0) throw new IllegalStateException("Merge found nothing in the packs");
			merge[0].choose(sword, "programmer_art");
			merge[0].choose(apple, com.freedomclient.ui.menu.PackMergePage.VANILLA);
			merge[0].show("diamond", sword);
		});
		context.waitTicks(8);
		context.takeScreenshot("merge_grid");
		context.runOnClient(client -> merge[0].openWindow(pickaxe));
		context.waitTicks(6);
		context.takeScreenshot("merge_window");
		context.runOnClient(client -> {
			merge[0].closeWindow();
			merge[0].setName("CI Merged");
			merge[0].merge();
		});
		context.waitFor(client -> !merge[0].isMerging(), 20 * 60);
		context.waitTicks(5);
		context.waitFor(client -> client.getOverlay() == null, 20 * 120);
		context.waitTicks(10);
		context.takeScreenshot("merge_done");
		context.runOnClient(client -> {
			java.nio.file.Path out = merge[0].output();
			if (out == null) throw new IllegalStateException("Merge did not write the pack");
			java.nio.file.Path items = out.resolve("assets/minecraft/textures/item");
			int pickaxeSize = pngWidth(items.resolve("diamond_pickaxe.png"));
			int swordSize = pngWidth(items.resolve("diamond_sword.png"));
			FreedomClient.LOGGER.info("[merge] {}: pickaxe {}px (auto, CI Pack), sword {}px (Programmer Art), golden apple {}", out.getFileName(),
					pickaxeSize, swordSize, java.nio.file.Files.exists(items.resolve("golden_apple.png")) ? "copied" : "left vanilla");
			if (pickaxeSize != 32) throw new IllegalStateException("the pickaxe should come from the CI Pack at 32px, not " + pickaxeSize);
			if (swordSize != 16) throw new IllegalStateException("the sword should come from Programmer Art at 16px, not " + swordSize);
			if (java.nio.file.Files.exists(items.resolve("golden_apple.png"))) throw new IllegalStateException("the golden apple was left vanilla but got copied");
			if (!java.nio.file.Files.exists(out.resolve("pack.mcmeta"))) throw new IllegalStateException("the merged pack has no pack.mcmeta");
			String id = com.freedomclient.pack.PackFiles.packId(out);
			if (!client.getResourcePackRepository().getSelectedIds().contains(id)) throw new IllegalStateException("the merged pack was not turned on");
			// Se quita para que lo que viene después se vea con las texturas de siempre.
			java.util.List<String> ids = new java.util.ArrayList<>(client.getResourcePackRepository().getSelectedIds());
			ids.remove(id);
			client.getResourcePackRepository().setSelected(ids);
			client.options.updateResourcePacks(client.getResourcePackRepository());
		});
		context.setScreen(() -> null);
		context.waitTicks(5);
		context.waitFor(client -> client.getOverlay() == null, 20 * 120);
	}

	private static int pngWidth(java.nio.file.Path file) {
		try (var input = java.nio.file.Files.newInputStream(file)) {
			int[] size = com.freedomclient.pack.PackFiles.pngSize(input);
			return size == null ? -1 : size[0];
		} catch (java.io.IOException e) {
			return -1;
		}
	}

	/** Fusión: del paquete de Minecraft (16x) al "CI Pack" (32x), con la espada pintada a la vista y un pico pasado. */
	private static void fusion(ClientGameTestContext context, java.nio.file.Path folder) {
		FreedomMenuScreen[] menu = new FreedomMenuScreen[1];
		com.freedomclient.ui.menu.PackFusionPage[] fusion = new com.freedomclient.ui.menu.PackFusionPage[1];
		net.minecraft.resources.Identifier sword = net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_sword.png");
		net.minecraft.resources.Identifier pickaxe = net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_pickaxe.png");
		net.minecraft.resources.Identifier axe = net.minecraft.resources.Identifier.withDefaultNamespace("textures/item/diamond_axe.png");
		context.setScreen(() -> {
			menu[0] = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			return menu[0];
		});
		context.waitTicks(3);
		context.runOnClient(client -> fusion[0] = menu[0].packsPage().openFusion());
		context.waitTicks(4);
		context.takeScreenshot("fusion_pick_yours");
		context.runOnClient(client -> fusion[0].useTarget(folder, "CI Pack"));
		context.waitTicks(4);
		context.takeScreenshot("fusion_pick_other");
		context.runOnClient(client -> {
			if (!fusion[0].chooseSource("vanilla")) throw new IllegalStateException("could not open the Minecraft pack in Fusion");
			FreedomClient.LOGGER.info("[fusion] vanilla: {} files at {}x", fusion[0].entryCount(), fusion[0].sourceResolution());
			fusion[0].show("diamond", sword);
			fusion[0].select(axe);
			if (fusion[0].add(pickaxe) != 1) throw new IllegalStateException("the diamond pickaxe is not in the Minecraft pack");
		});
		context.waitTicks(8);
		context.takeScreenshot("fusion_browse");
		context.runOnClient(client -> {
			java.nio.file.Path file = folder.resolve("assets/minecraft/textures/item/diamond_pickaxe.png");
			try (var input = java.nio.file.Files.newInputStream(file)) {
				int[] size = com.freedomclient.pack.PackFiles.pngSize(input);
				FreedomClient.LOGGER.info("[fusion] added {} {}x{}", file.getFileName(), size[0], size[1]);
				if (size[0] != 32) throw new IllegalStateException("the pickaxe was added at " + size[0] + "px instead of 32");
			} catch (java.io.IOException e) {
				throw new RuntimeException("the pickaxe was not added to the pack", e);
			}
		});
		context.setScreen(() -> null);
	}

	/** Cada efecto de encantamiento de Visuals con una espada y un peto encantados, en primera persona y en el inventario. */
	private static void glints(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
		singleplayer.getServer().runCommand("item replace entity @a weapon.mainhand with diamond_sword[enchantments={sharpness:5}]");
		singleplayer.getServer().runCommand("item replace entity @a armor.chest with diamond_chestplate[enchantments={protection:4}]");
		singleplayer.getServer().runCommand("item replace entity @a armor.head with netherite_helmet[enchantments={protection:4}]");
		singleplayer.getServer().runCommand("item replace entity @a armor.legs with netherite_leggings[enchantments={protection:4}]");
		singleplayer.getServer().runCommand("item replace entity @a armor.feet with netherite_boots[enchantments={protection:4}]");
		for (String style : new String[] {"Blossom", "Night", "Aurora", "Frost", "Ember", "Storm", "Void", "Toxic"}) {
			context.runOnClient(client -> {
				setMode(FreedomClient.getModuleManager().get(VisualsModule.class), "Glint color", style);
				client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			});
			context.waitTicks(3);
			context.waitFor(client -> client.getOverlay() == null, 20 * 60);
			context.waitTicks(20);
			context.takeScreenshot("glint_" + style.toLowerCase(Locale.ROOT) + "_hand");
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(10);
			context.takeScreenshot("glint_" + style.toLowerCase(Locale.ROOT) + "_armor");
			context.waitTicks(15);
			context.takeScreenshot("glint_" + style.toLowerCase(Locale.ROOT) + "_armor_later");
			if (style.equals("Storm")) closeup(context, "storm", 12, 6, 12, 18);
			if (style.equals("Blossom")) closeup(context, "blossom", 6, 12, 4, 20);
			if (style.equals("Frost")) closeup(context, "frost", 6, 12, 4, 20);
			// Night: 7,2 s en la espada y 6 s en la armadura para pillar alguna estrella fugaz (cada 7 a 11 s por cuadro).
			if (style.equals("Night")) closeup(context, "night", 12, 12, 6, 20);
			// Void: cada 4,2 s se lo traga el agujero negro; fotos cada 0,3 s durante 3,6 s.
			if (style.equals("Void")) closeup(context, "void", 12, 6, 8, 8);
			if (style.equals("Toxic")) closeup(context, "toxic", 6, 8, 4, 12);
		}
		enchantEffects(context);
		context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(VisualsModule.class), "Glint color", "Vanilla"));
		context.waitTicks(3);
		context.waitFor(client -> client.getOverlay() == null, 20 * 60);
		singleplayer.getServer().runCommand("item replace entity @a weapon.mainhand with diamond_sword[damage=1500]");
		singleplayer.getServer().runCommand("item replace entity @a armor.chest with diamond_chestplate[damage=500]");
		singleplayer.getServer().runCommand("item replace entity @a armor.head with diamond_helmet");
		singleplayer.getServer().runCommand("item replace entity @a armor.legs with iron_leggings");
		singleplayer.getServer().runCommand("item replace entity @a armor.feet with golden_boots");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
	}

	/**
	 * Un efecto de cerca: la espada encantada en grande y luego tu jugador con la armadura en la página de efectos,
	 * con varias capturas seguidas (en Storm, 3,6 s de espada para pillar un rayo por el contorno y 10,8 s de armadura,
	 * que tiene una descarga cada 7 a 10 s; en Blossom, las flores cayendo).
	 */
	private static void closeup(ClientGameTestContext context, String name, int itemShots, int itemGap, int armorShots, int armorGap) {
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		context.setScreen(() -> new BigItemScreen(net.minecraft.client.Minecraft.getInstance().player.getMainHandItem()));
		for (int i = 0; i < itemShots; i++) {
			context.waitTicks(itemGap);
			context.takeScreenshot("glint_" + name + "_item_" + i);
		}
		FreedomMenuScreen[] menu = new FreedomMenuScreen[1];
		context.setScreen(() -> {
			menu[0] = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			return menu[0];
		});
		context.runOnClient(client -> menu[0].packsPage().openEffects());
		for (int i = 0; i < armorShots; i++) {
			context.waitTicks(armorGap);
			context.takeScreenshot("glint_" + name + "_armor_" + i);
		}
		context.setScreen(() -> null);
	}

	/** Un objeto en grande en el centro de la pantalla, para ver de cerca su brillo. */
	private static final class BigItemScreen extends net.minecraft.client.gui.screens.Screen {
		private final net.minecraft.world.item.ItemStack stack;

		BigItemScreen(net.minecraft.world.item.ItemStack stack) {
			super(net.minecraft.network.chat.Component.literal("Item"));
			this.stack = stack;
		}

		@Override
		public void render(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			graphics.fill(0, 0, width, height, 0xFF1E2028);
			float scale = Math.min(width, height) / 16.0F * 0.8F;
			graphics.pose().pushMatrix();
			graphics.pose().translate(width / 2.0F - 8.0F * scale, height / 2.0F - 8.0F * scale);
			graphics.pose().scale(scale, scale);
			graphics.renderItem(stack, 0, 0);
			graphics.pose().popMatrix();
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}

	/** Packs → Enchant effects: la entrada de la lista, el elegido, probar otros al pasar el ratón y elegir otro. */
	private static void enchantEffects(ClientGameTestContext context) {
		FreedomMenuScreen[] menu = new FreedomMenuScreen[1];
		com.freedomclient.ui.menu.EnchantEffectsPage[] page = new com.freedomclient.ui.menu.EnchantEffectsPage[1];
		context.runOnClient(client -> {
			client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			VisualsModule.selectGlint("Blossom");
		});
		context.setScreen(() -> {
			menu[0] = FreedomMenuScreen.forTab(FreedomMenuScreen.Tab.PACKS);
			return menu[0];
		});
		context.waitTicks(5);
		context.takeScreenshot("packs_effects_entry");
		context.runOnClient(client -> page[0] = menu[0].packsPage().openEffects());
		context.waitTicks(12);
		context.takeScreenshot("effects_blossom");
		for (String style : new String[] {"Night", "Ember", "Frost"}) {
			context.runOnClient(client -> page[0].tryStyle(style));
			context.waitTicks(12);
			context.takeScreenshot("effects_try_" + style.toLowerCase(Locale.ROOT));
		}
		context.runOnClient(client -> {
			page[0].tryStyle(null);
			VisualsModule.selectGlint("Storm");
		});
		context.waitTicks(12);
		context.takeScreenshot("effects_storm");
		context.setScreen(() -> null);
		context.runOnClient(client -> {
			// Al salir ya no se prueba nada: se queda el elegido.
			String current = com.freedomclient.module.visual.GlintStyles.current();
			FreedomClient.LOGGER.info("[effects] after closing: {}", current);
			if (!current.equals("Storm")) throw new IllegalStateException("the glint should be Storm after closing, not " + current);
		});
	}

	private static void shoot(ClientGameTestContext context, String name, net.minecraft.client.CameraType camera, Class<?>... types) {
		context.runOnClient(client -> {
			for (Class<?> type : types) cosmetic(type).setEnabled(true);
			client.options.setCameraType(camera);
		});
		context.waitTicks(12);
		context.takeScreenshot(name);
		context.runOnClient(client -> {
			for (Class<?> type : types) cosmetic(type).setEnabled(false);
		});
	}

	private static void setMode(Module module, String name, String value) {
		for (Setting<?> setting : module.getSettings()) {
			if (setting instanceof ModeSetting mode && mode.getName().equals(name)) mode.set(value);
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.getInput().resizeWindow(1920, 1080);

		// Menú principal propio.
		// La primera vez que se abre una versión salen las novedades.
		context.waitFor(client -> client.screen instanceof com.freedomclient.ui.scene.WhatsNewScreen, 20 * 30);
		context.waitTicks(10);
		context.takeScreenshot("whats_new");
		context.runOnClient(client -> client.screen.onClose());
		context.waitFor(client -> client.screen instanceof com.freedomclient.ui.scene.FreedomTitleScreen);
		context.waitTicks(20);
		context.takeScreenshot("title_screen");

		// Fondos del menú principal: noche estrellada y día.
		context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(CustomScreensModule.class), "Menu sky", "Starry night"));
		context.waitTicks(3);
		context.takeScreenshot("title_night");
		context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(CustomScreensModule.class), "Menu sky", "Day"));
		context.waitTicks(3);
		context.takeScreenshot("title_day");
		context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(CustomScreensModule.class), "Menu sky", "Sunset"));

		// Tema Neon: noche de tormenta, logo en azul y amarillo, y el menú con la paleta de Neon.
		context.runOnClient(client -> {
			com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.NEON);
			com.freedomclient.ui.scene.PixelSky.forcedLightning = 90;
		});
		context.waitTicks(3);
		context.takeScreenshot("title_neon");
		context.runOnClient(client -> client.setScreen(new FreedomMenuScreen()));
		context.waitTicks(10);
		context.takeScreenshot("menu_neon");
		// Ajustes de un mod con el tema Neon (deslizador, interruptores y líneas de sección con el degradado).
		context.setScreen(() -> {
			FreedomMenuScreen screen = new FreedomMenuScreen();
			screen.openModule(FreedomClient.getModuleManager().get(com.freedomclient.module.performance.ParticleLimiterModule.class));
			return screen;
		});
		context.waitTicks(10);
		context.takeScreenshot("menu_neon_particles");
		context.runOnClient(client -> {
			client.screen.onClose();
			com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.RED_SUNSET);
			com.freedomclient.ui.scene.PixelSky.forcedLightning = -1;
		});
		context.waitTicks(5);

		// Temas fantasmita: cielo rosa con fantasmas y el callejón de neón, en el menú principal.
		for (com.freedomclient.ui.theme.ThemePreset ghostTheme : new com.freedomclient.ui.theme.ThemePreset[] {
				com.freedomclient.ui.theme.ThemePreset.PINK_GHOST, com.freedomclient.ui.theme.ThemePreset.NEON_ALLEY}) {
			context.runOnClient(client -> com.freedomclient.ui.theme.ThemeManager.setPreset(ghostTheme));
			context.waitTicks(3);
			context.takeScreenshot("title_" + ghostTheme.name().toLowerCase(Locale.ROOT));
		}
		context.runOnClient(client -> com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.RED_SUNSET));

		// Abrir y cerrar Singleplayer y Multiplayer desde el menú principal (antes crasheaba al volver).
		// Con Client Screens → Other menus llevan el cielo del tema y los botones del cliente.
		context.runOnClient(client -> client.setScreen(new SelectWorldScreen(client.screen)));
		context.waitTicks(20);
		context.takeScreenshot("singleplayer_themed");
		context.runOnClient(client -> client.screen.onClose());
		context.waitTicks(20);
		context.runOnClient(client -> client.setScreen(new JoinMultiplayerScreen(client.screen)));
		context.waitTicks(20);
		context.takeScreenshot("multiplayer_themed");
		context.runOnClient(client -> client.screen.onClose());
		context.waitTicks(20);
		context.takeScreenshot("title_after_menus");

		// Crash Guard: se le pasa un informe de crasheo como el que genera el bucle del juego. (Lanzar la excepción
		// dentro de un tick rompe la sincronización tick a tick de las pruebas, así que se llama directamente.)
		context.runOnClient(client -> CrashGuardModule.tryRecover(client,
				new CrashReport("Ticking screen", new IllegalStateException("FreedomClient Crash Guard test"))));
		context.waitFor(client -> client.screen instanceof CrashGuardScreen, 20 * 10);
		context.waitTicks(10);
		context.takeScreenshot("crash_guard");
		context.setScreen(() -> null);
		context.waitFor(client -> client.screen instanceof com.freedomclient.ui.scene.FreedomTitleScreen);

		// Pantalla de carga: se fuerza una recarga de recursos para verla.
		context.runOnClient(client -> client.reloadResourcePacks());
		context.waitTicks(30);
		context.takeScreenshot("loading_screen");
		context.waitFor(client -> client.getOverlay() == null, 20 * 120);

		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			singleplayer.getClientWorld().waitForChunksRender();
			// Chunk Preloader en marcha durante toda la prueba (despacio), para comprobar que no rompe nada.
			context.runOnClient(client -> {
				var preloader = FreedomClient.getModuleManager().get(com.freedomclient.module.performance.ChunkPreloaderModule.class);
				setMode(preloader, "Speed", "Gentle");
				preloader.setEnabled(true);
			});
			for (String command : SETUP_COMMANDS) {
				singleplayer.getServer().runCommand(command);
			}
			// Baja el hambre para ver la vista previa de AppleSkin.
			singleplayer.getServer().runOnServer(server -> server.getPlayerList().getPlayers()
					.forEach(player -> player.getFoodData().setFoodLevel(12)));

			context.runOnClient(client -> {
				for (Module module : FreedomClient.getModuleManager().getModules()) {
					if (module instanceof HudModule) module.setEnabled(true);
				}
			});
			context.waitTicks(40);
			glints(context, singleplayer);
			// Quita las notificaciones de logros para que no tapen las capturas.
			context.runOnClient(client -> client.getToastManager().clear());
			context.waitTicks(2);
			context.takeScreenshot("hud");

			// Un waypoint delante del jugador.
			context.runOnClient(client -> {
				var player = client.player;
				com.freedomclient.waypoint.WaypointStore.add(new com.freedomclient.waypoint.Waypoint("Base",
						player.getBlockX() + 2, player.getBlockY(), player.getBlockZ() + 12,
						player.level().dimension().toString(), 0xFF5DADE2, false));
			});
			context.waitTicks(5);
			context.takeScreenshot("waypoint");

			// Cosméticos en tercera persona (de espaldas: alas y capa; de frente: halo).
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			context.waitTicks(10);
			context.takeScreenshot("cosmetics_back");
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(10);
			context.takeScreenshot("cosmetics_front");

			// Estilos de halo y reacciones de las mascotas (de frente).
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(HaloCosmetic.class), "Style", "Crown"));
			context.waitTicks(5);
			context.takeScreenshot("halo_crown");
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(HaloCosmetic.class), "Style", "Horns"));
			context.waitTicks(5);
			context.takeScreenshot("halo_horns");
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(HaloCosmetic.class), "Style", "Broken"));
			context.runOnClient(client -> PetBehavior.forceMood(PetBehavior.Mood.WAVE));
			context.waitTicks(10);
			context.takeScreenshot("pets_wave");
			context.runOnClient(client -> PetBehavior.forceMood(PetBehavior.Mood.SLEEP));
			context.waitTicks(10);
			context.takeScreenshot("pets_sleep");
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(HaloCosmetic.class), "Style", "Ring"));

			// Soul Scythe a la espalda: sola (sin alas ni capa) y con las alas, de espaldas y de lado.
			context.runOnClient(client -> {
				var manager = FreedomClient.getModuleManager();
				manager.get(com.freedomclient.cosmetic.ScytheCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.WingsCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.CapeCosmetic.class).setEnabled(false);
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			});
			context.waitTicks(10);
			context.takeScreenshot("scythe_back");
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 90.0F));
			context.waitTicks(10);
			context.takeScreenshot("scythe_side");
			context.runOnClient(client -> {
				client.player.setYRot(client.player.getYRot() - 90.0F);
				var manager = FreedomClient.getModuleManager();
				manager.get(com.freedomclient.cosmetic.WingsCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.CapeCosmetic.class).setEnabled(true);
			});
			context.waitTicks(10);
			context.takeScreenshot("scythe_with_wings");
			// Estilo Classic sin aura, para comparar con el 3D.
			context.runOnClient(client -> {
				var manager = FreedomClient.getModuleManager();
				var scythe = manager.get(com.freedomclient.cosmetic.ScytheCosmetic.class);
				setMode(scythe, "Style", "Classic");
				scythe.ghostAura.set(false);
				manager.get(com.freedomclient.cosmetic.WingsCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.CapeCosmetic.class).setEnabled(false);
			});
			context.waitTicks(10);
			context.takeScreenshot("scythe_classic");
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(com.freedomclient.cosmetic.ScytheCosmetic.class), "Style", "3D"));
			context.waitTicks(5);
			context.takeScreenshot("scythe_3d_no_aura");
			context.runOnClient(client -> {
				var manager = FreedomClient.getModuleManager();
				var scythe = manager.get(com.freedomclient.cosmetic.ScytheCosmetic.class);
				setMode(scythe, "Style", "3D");
				scythe.ghostAura.set(true);
				manager.get(com.freedomclient.cosmetic.WingsCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.CapeCosmetic.class).setEnabled(true);
			});
			// En primera persona el aura fantasmal no debe verse (ni partículas delante de la cámara).
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.waitTicks(40);
			context.takeScreenshot("scythe_first_person");
			context.runOnClient(client -> FreedomClient.getModuleManager().get(com.freedomclient.cosmetic.ScytheCosmetic.class).setEnabled(false));

			// Cosméticos Neon: mochila, mascota Funko, estela de rayo, pasos eléctricos y aura de descargas.
			context.runOnClient(client -> {
				var manager = FreedomClient.getModuleManager();
				manager.get(com.freedomclient.cosmetic.WingsCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.CapeCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.NeonPackCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.NeonPetCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.LightningTrailCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.NeonStepsCosmetic.class).setEnabled(true);
				setMode(manager.get(com.freedomclient.cosmetic.AuraCosmetic.class), "Style", "Neon discharges");
				PetBehavior.forceMood(PetBehavior.Mood.IDLE);
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			});
			// Unos pasos hacia delante para que salgan la estela y las líneas de los pies.
			for (int i = 0; i < 14; i++) {
				context.runOnClient(client -> {
					var player = client.player;
					float yaw = player.getYRot() * net.minecraft.util.Mth.DEG_TO_RAD;
					player.setPos(player.getX() - net.minecraft.util.Mth.sin(yaw) * 0.22, player.getY(), player.getZ() + net.minecraft.util.Mth.cos(yaw) * 0.22);
				});
				context.waitTicks(1);
			}
			context.takeScreenshot("neon_back");
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 90.0F));
			context.waitTicks(6);
			context.takeScreenshot("neon_side");
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 90.0F));
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(10);
			context.takeScreenshot("neon_front");
			// Golpe Neon: normal (una descarga) y crítico (varias), en el soporte de armadura.
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.runOnClient(client -> {
				for (var entity : client.level.entitiesForRendering()) {
					if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
						FreedomClient.getModuleManager().get(HitParticlesModule.class).neonHit(entity, false);
					}
				}
			});
			context.waitTicks(2);
			context.takeScreenshot("neon_hit");
			context.runOnClient(client -> {
				for (var entity : client.level.entitiesForRendering()) {
					if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
						FreedomClient.getModuleManager().get(HitParticlesModule.class).neonHit(entity, true);
					}
				}
			});
			context.waitTicks(2);
			context.takeScreenshot("neon_crit");
			context.runOnClient(client -> {
				var manager = FreedomClient.getModuleManager();
				manager.get(com.freedomclient.cosmetic.NeonPackCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.NeonPetCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.LightningTrailCosmetic.class).setEnabled(false);
				manager.get(com.freedomclient.cosmetic.NeonStepsCosmetic.class).setEnabled(false);
				setMode(manager.get(com.freedomclient.cosmetic.AuraCosmetic.class), "Style", "Angel light");
				manager.get(com.freedomclient.cosmetic.WingsCosmetic.class).setEnabled(true);
				manager.get(com.freedomclient.cosmetic.CapeCosmetic.class).setEnabled(true);
			});
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

			// Cosméticos nuevos (Bee Swarm, FNAF, OneShot, Halloween, flores y capas), cada grupo por separado.
			Class<?>[] defaults = {com.freedomclient.cosmetic.WingsCosmetic.class, HaloCosmetic.class, com.freedomclient.cosmetic.CapeCosmetic.class,
					com.freedomclient.cosmetic.PetCosmetic.class, com.freedomclient.cosmetic.CloudPetCosmetic.class, com.freedomclient.cosmetic.AuraCosmetic.class};
			context.runOnClient(client -> {
				for (Class<?> type : defaults) cosmetic(type).setEnabled(false);
				PetBehavior.forceMood(PetBehavior.Mood.IDLE);
			});
			shoot(context, "mask_diamond", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.DiamondMaskCosmetic.class);
			shoot(context, "mask_demon", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.DemonMaskCosmetic.class);
			shoot(context, "mask_gummy", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.GummyMaskCosmetic.class);
			shoot(context, "back_tide_popper", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.TidePopperCosmetic.class);
			shoot(context, "back_dark_scythe", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.DarkScytheCosmetic.class);
			shoot(context, "back_gummyballer", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.GummyballerCosmetic.class);
			shoot(context, "bee_pets", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.WindyBeeCosmetic.class,
					com.freedomclient.cosmetic.vox.TabbyBeeCosmetic.class);
			shoot(context, "fnaf_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.FreddyHatCosmetic.class,
					com.freedomclient.cosmetic.vox.FreddyPetCosmetic.class);
			// Mr. Cupcake: parado a tu lado y a mitad de un salto después de alejarte un poco.
			shoot(context, "cupcake_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.CupcakePetCosmetic.class);
			context.runOnClient(client -> {
				cosmetic(com.freedomclient.cosmetic.vox.CupcakePetCosmetic.class).setEnabled(true);
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			});
			context.waitTicks(12);
			context.takeScreenshot("cupcake_back");
			singleplayer.getServer().runCommand("execute as @a at @s run tp @s ^ ^ ^3");
			context.waitTicks(9);
			context.takeScreenshot("cupcake_hop");
			context.waitTicks(40);
			context.runOnClient(client -> cosmetic(com.freedomclient.cosmetic.vox.CupcakePetCosmetic.class).setEnabled(false));
			// Bufanda de Niko de lado: las puntas van hacia atrás.
			context.runOnClient(client -> {
				cosmetic(com.freedomclient.cosmetic.vox.NikoScarfCosmetic.class).setEnabled(true);
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
				client.player.setYRot(client.player.getYRot() + 90.0F);
			});
			context.waitTicks(25);
			context.takeScreenshot("scarf_side");
			context.runOnClient(client -> {
				client.player.setYRot(client.player.getYRot() - 90.0F);
				cosmetic(com.freedomclient.cosmetic.vox.NikoScarfCosmetic.class).setEnabled(false);
			});
			context.waitTicks(25);
			// Hide Armor: sin casco ni pechera, pantalones ni botas (la armadura de las pruebas sigue puesta).
			context.runOnClient(client -> FreedomClient.getModuleManager().get(com.freedomclient.module.visual.HideArmorModule.class).setEnabled(true));
			shoot(context, "hide_armor", net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
			context.runOnClient(client -> FreedomClient.getModuleManager().get(com.freedomclient.module.visual.HideArmorModule.class).setEnabled(false));
			// Mascotas nuevas y sus emociones: corazoncitos, sonrojadas y volando con élitros.
			Class<?>[] pets = {com.freedomclient.cosmetic.vox.FreddyPetCosmetic.class, com.freedomclient.cosmetic.vox.MadelinePetCosmetic.class,
					com.freedomclient.cosmetic.vox.VerityPetCosmetic.class, com.freedomclient.cosmetic.vox.TabbyBeeCosmetic.class};
			context.runOnClient(client -> PetBehavior.forceEmotion(PetBehavior.Emotion.HEARTS));
			context.waitTicks(16);
			shoot(context, "pets_hearts", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, pets);
			context.runOnClient(client -> PetBehavior.forceEmotion(PetBehavior.Emotion.BLUSH));
			shoot(context, "pets_blush", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, pets);
			context.runOnClient(client -> PetBehavior.forceEmotion(PetBehavior.Emotion.NONE));
			context.runOnClient(client -> PetBehavior.forceFlying(true));
			shoot(context, "pets_flying", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.FreddyPetCosmetic.class,
					com.freedomclient.cosmetic.vox.MadelinePetCosmetic.class, com.freedomclient.cosmetic.vox.VerityPetCosmetic.class,
					com.freedomclient.cosmetic.vox.CupcakePetCosmetic.class);
			shoot(context, "pets_flying_2", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.NikoPetCosmetic.class,
					com.freedomclient.cosmetic.vox.TabbyBeeCosmetic.class, com.freedomclient.cosmetic.NeonPetCosmetic.class);
			context.runOnClient(client -> PetBehavior.forceFlying(false));
			shoot(context, "madeline_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.MadelinePetCosmetic.class);
			// Ghostie dando vueltas, con el aura de fantasmas; y en cada estado: corazones, dormido (AFK), con poca vida
			// (escondido detrás) y volando con élitros.
			shoot(context, "ghost_pet_aura", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.GhostPetCosmetic.class,
					com.freedomclient.cosmetic.vox.GhostAuraCosmetic.class);
			shoot(context, "ghost_aura_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.GhostAuraCosmetic.class);
			context.runOnClient(client -> PetBehavior.forceEmotion(PetBehavior.Emotion.HEARTS));
			shoot(context, "ghost_pet_hearts", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.GhostPetCosmetic.class);
			context.runOnClient(client -> PetBehavior.forceEmotion(PetBehavior.Emotion.NONE));
			context.runOnClient(client -> PetBehavior.forceMood(PetBehavior.Mood.SLEEP));
			context.waitTicks(2);
			shoot(context, "ghost_pet_sleep", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.GhostPetCosmetic.class);
			context.runOnClient(client -> PetBehavior.forceMood(PetBehavior.Mood.WAVE));
			context.waitTicks(2);
			shoot(context, "ghost_pet_wave", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.GhostPetCosmetic.class);
			context.runOnClient(client -> PetBehavior.forceMood(PetBehavior.Mood.IDLE));
			context.runOnClient(client -> PetBehavior.forceFlying(true));
			shoot(context, "ghost_pet_flying", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.GhostPetCosmetic.class);
			context.runOnClient(client -> PetBehavior.forceFlying(false));
			shoot(context, "black_hole_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK,
					com.freedomclient.cosmetic.vox.BlackHoleBackpackCosmetic.class);
			context.runOnClient(client -> setMode((Module) cosmetic(com.freedomclient.cosmetic.vox.BlackHoleBackpackCosmetic.class), "Style", "Void"));
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 60.0F));
			shoot(context, "black_hole_void_side", net.minecraft.client.CameraType.THIRD_PERSON_BACK,
					com.freedomclient.cosmetic.vox.BlackHoleBackpackCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 60.0F));
			shoot(context, "guitar_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.GuitarCosmetic.class);
			shoot(context, "star_guitar_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.StarGuitarCosmetic.class);
			shoot(context, "hades_guitar_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.HadesGuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 150.0F));
			shoot(context, "hades_guitar_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.HadesGuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 150.0F));
			shoot(context, "juliet_guitar_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.JulietGuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 150.0F));
			shoot(context, "juliet_guitar_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.JulietGuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 150.0F));
			// Blossom: la guitarra de flor de cerezo a la espalda, de espaldas y de lado.
			shoot(context, "blossom_guitar_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.BlossomGuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 60.0F));
			shoot(context, "blossom_guitar_side", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.BlossomGuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 60.0F));
			// Void Keys: el aro de teclas alrededor y tu jugador flotando, de espaldas, de frente y de lado.
			shoot(context, "void_keys_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.VoidKeysCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 150.0F));
			shoot(context, "void_keys_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.VoidKeysCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 60.0F));
			shoot(context, "void_keys_side", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.VoidKeysCosmetic.class);
			// Pose fija de prueba (brazo derecho recto hacia delante, el izquierdo abierto, pierna derecha atrás, la
			// izquierda adelante, el cuerpo inclinado) para la comprobación con números.
			context.runOnClient(client -> {
				com.freedomclient.cosmetic.vox.VoidKeysMotion.Pose test = new com.freedomclient.cosmetic.vox.VoidKeysMotion.Pose();
				test.lift = 3;
				test.pitch = 0.3;
				test.rArmX = -1.57;
				test.lArmZ = 1.2;
				test.rLegX = 0.6;
				test.lLegX = -0.4;
				com.freedomclient.cosmetic.vox.VoidKeysCosmetic.testPose = test;
			});
			// Comprobación con números: la misma cadena de transformaciones que el juego (giro del cuerpo, flotar,
			// volteo y escala del modelo, partes reales del PlayerModel) frente a las cuentas del diseño.
			context.runOnClient(client -> checkVoidKeysChain(client, 0.0F));
			context.runOnClient(client -> checkVoidKeysChain(client, 37.0F));
			context.runOnClient(client -> com.freedomclient.cosmetic.vox.VoidKeysCosmetic.testPose = null);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 90.0F));
			// Emote de tocar la guitarra (tecla X): Hades en las manos, de frente y de espaldas, y la Electric Guitar.
			for (Class<?> guitarType : new Class<?>[] {com.freedomclient.cosmetic.vox.HadesGuitarCosmetic.class, com.freedomclient.cosmetic.vox.JulietGuitarCosmetic.class,
					com.freedomclient.cosmetic.vox.VoidKeysCosmetic.class, com.freedomclient.cosmetic.vox.GuitarCosmetic.class,
					com.freedomclient.cosmetic.vox.BlossomGuitarCosmetic.class}) {
				String name = guitarType == com.freedomclient.cosmetic.vox.GuitarCosmetic.class ? "electric"
						: guitarType == com.freedomclient.cosmetic.vox.BlossomGuitarCosmetic.class ? "blossom"
						: guitarType == com.freedomclient.cosmetic.vox.JulietGuitarCosmetic.class ? "juliet"
						: guitarType == com.freedomclient.cosmetic.vox.VoidKeysCosmetic.class ? "voidkeys" : "hades";
				context.runOnClient(client -> {
					cosmetic(guitarType).setEnabled(true);
					client.player.setYRot(client.player.getYRot() + 150.0F);
					client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
					com.freedomclient.cosmetic.vox.GuitarEmote.start(client);
				});
				// Void Keys tarda 1,5 s en entrar en la pose de tocar: se le deja tocar un poco más.
				context.waitTicks(name.equals("voidkeys") ? 70 : 16);
				context.takeScreenshot("guitar_emote_" + name + "_front");
				context.runOnClient(client -> {
					FreedomClient.LOGGER.info("[guitar] test: playing {} volume {} song {}", com.freedomclient.cosmetic.vox.GuitarEmote.isPlaying(),
							com.freedomclient.cosmetic.vox.GuitarMusic.volume(), com.freedomclient.cosmetic.vox.GuitarMusic.playingSong());
					client.player.setYRot(client.player.getYRot() - 150.0F);
					client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				});
				context.waitTicks(4);
				context.takeScreenshot("guitar_emote_" + name + "_back");
				if (name.equals("voidkeys")) {
					// El primer drop de Flow (49,2 s): el orbe cargándose sobre la cabeza y, justo después, el pilar.
					context.runOnClient(client -> com.freedomclient.cosmetic.vox.GuitarEmote.seekForTest(48.6));
					context.waitTicks(3);
					context.takeScreenshot("guitar_emote_voidkeys_charge");
					context.runOnClient(client -> com.freedomclient.cosmetic.vox.GuitarEmote.seekForTest(49.35));
					context.waitTicks(3);
					context.takeScreenshot("guitar_emote_voidkeys_drop");
					context.runOnClient(client -> com.freedomclient.cosmetic.vox.GuitarEmote.seekForTest(49.9));
					context.waitTicks(3);
					context.takeScreenshot("guitar_emote_voidkeys_drop_late");
				}
				context.runOnClient(client -> {
					com.freedomclient.cosmetic.vox.GuitarEmote.stop(client, "test");
					cosmetic(guitarType).setEnabled(false);
				});
			}
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 70.0F));
			shoot(context, "guitar_side", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.GuitarCosmetic.class);
			context.runOnClient(client -> client.player.setYRot(client.player.getYRot() - 70.0F));
			context.runOnClient(client -> setMode((Module) cosmetic(HaloCosmetic.class), "Style", "Sun & Moon"));
			shoot(context, "halo_sun_moon", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, HaloCosmetic.class);
			context.runOnClient(client -> setMode((Module) cosmetic(HaloCosmetic.class), "Style", "Ring"));
			context.runOnClient(client -> setMode((Module) cosmetic(com.freedomclient.cosmetic.AuraCosmetic.class), "Style", "Clouds"));
			context.waitTicks(1);
			context.runOnClient(client -> cosmetic(com.freedomclient.cosmetic.AuraCosmetic.class).setEnabled(true));
			context.waitTicks(60);
			shoot(context, "aura_clouds", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.AuraCosmetic.class);
			context.runOnClient(client -> setMode((Module) cosmetic(com.freedomclient.cosmetic.AuraCosmetic.class), "Style", "Angel light"));
			// Muro de energía de Neon: el jugador avanza unos pasos con el rastro y los pasos puestos.
			context.runOnClient(client -> {
				cosmetic(com.freedomclient.cosmetic.LightningTrailCosmetic.class).setEnabled(true);
				cosmetic(com.freedomclient.cosmetic.NeonStepsCosmetic.class).setEnabled(true);
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
			});
			for (int step = 0; step < 14; step++) {
				singleplayer.getServer().runCommand("execute as @a at @s run tp @s ^ ^ ^-0.25");
				context.waitTicks(1);
			}
			context.waitTicks(2);
			context.takeScreenshot("neon_wall");
			context.runOnClient(client -> {
				cosmetic(com.freedomclient.cosmetic.LightningTrailCosmetic.class).setEnabled(false);
				cosmetic(com.freedomclient.cosmetic.NeonStepsCosmetic.class).setEnabled(false);
			});
			for (int step = 0; step < 14; step++) singleplayer.getServer().runCommand("execute as @a at @s run tp @s ^ ^ ^0.25");
			context.waitTicks(30);
			// Élitros con el diseño de la capa de FreedomClient.
			singleplayer.getServer().runCommand("item replace entity @a armor.chest with elytra");
			shoot(context, "elytra_cape", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.CapeCosmetic.class);
			// Élitros ocultos con Hide Armor: la capa tiene que verse igual.
			context.runOnClient(client -> {
				Module hide = FreedomClient.getModuleManager().get(com.freedomclient.module.visual.HideArmorModule.class);
				for (Setting<?> setting : hide.getSettings()) {
					if (setting instanceof com.freedomclient.setting.BooleanSetting flag && flag.getName().equals("Elytra")) flag.set(true);
				}
				hide.setEnabled(true);
			});
			shoot(context, "elytra_hidden_cape", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.CardCapeCosmetic.class);
			context.runOnClient(client -> FreedomClient.getModuleManager().get(com.freedomclient.module.visual.HideArmorModule.class).setEnabled(false));
			singleplayer.getServer().runCommand("item replace entity @a armor.chest with air");
			shoot(context, "oneshot_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.NikoHatCosmetic.class,
					com.freedomclient.cosmetic.vox.NikoScarfCosmetic.class, com.freedomclient.cosmetic.vox.NikoPetCosmetic.class);
			shoot(context, "oneshot_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.vox.NikoHatCosmetic.class,
					com.freedomclient.cosmetic.vox.NikoScarfCosmetic.class, com.freedomclient.cosmetic.vox.SunBackpackCosmetic.class);
			shoot(context, "pumpkin_happy", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.JackOLanternCosmetic.class);
			context.runOnClient(client -> {
				((com.freedomclient.cosmetic.vox.JackOLanternCosmetic) cosmetic(com.freedomclient.cosmetic.vox.JackOLanternCosmetic.class)).forceEvil(true);
				cosmetic(com.freedomclient.cosmetic.vox.JackOLanternCosmetic.class).setEnabled(true);
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
			});
			context.waitTicks(3);
			context.takeScreenshot("pumpkin_evil");
			context.runOnClient(client -> cosmetic(com.freedomclient.cosmetic.vox.JackOLanternCosmetic.class).setEnabled(false));
			// Mascota Neon rehecha.
			shoot(context, "neon_pet_new", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.NeonPetCosmetic.class);
			// Con armadura: casco y máscara por fuera de él, pechera y mascota de hombro, élitros con alas y guadaña.
			singleplayer.getServer().runCommand("item replace entity @a armor.head with iron_helmet");
			singleplayer.getServer().runCommand("item replace entity @a armor.chest with diamond_chestplate");
			shoot(context, "armor_mask_front", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.vox.DemonMaskCosmetic.class,
					com.freedomclient.cosmetic.vox.FreddyPetCosmetic.class);
			singleplayer.getServer().runCommand("item replace entity @a armor.head with air");
			singleplayer.getServer().runCommand("item replace entity @a armor.chest with elytra");
			shoot(context, "elytra_back", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.WingsCosmetic.class,
					com.freedomclient.cosmetic.vox.DarkScytheCosmetic.class);
			singleplayer.getServer().runCommand("item replace entity @a armor.chest with air");
			// Angel Devil rehecha y la capa en sus dos estilos.
			shoot(context, "angel_devil_pet", net.minecraft.client.CameraType.THIRD_PERSON_FRONT, com.freedomclient.cosmetic.PetCosmetic.class,
					com.freedomclient.cosmetic.WingsCosmetic.class, HaloCosmetic.class);
			shoot(context, "cape_angel", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.CapeCosmetic.class);
			context.runOnClient(client -> setMode((Module) cosmetic(com.freedomclient.cosmetic.CapeCosmetic.class), "Style", "Neon"));
			shoot(context, "cape_neon", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.CapeCosmetic.class);
			context.runOnClient(client -> setMode((Module) cosmetic(com.freedomclient.cosmetic.CapeCosmetic.class), "Style", "Angel Devil"));
			shoot(context, "cape_card", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.CardCapeCosmetic.class);
			shoot(context, "cape_angel_sky", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.AngelSkyCapeCosmetic.class);
			context.runOnClient(client -> setMode((Module) cosmetic(com.freedomclient.cosmetic.AngelSkyCapeCosmetic.class), "Style", "Black & White"));
			shoot(context, "cape_angel_sky_mono", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.AngelSkyCapeCosmetic.class);
			shoot(context, "cape_neon_card", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.NeonCardCapeCosmetic.class);
			shoot(context, "cape_chess", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.ChessCapeCosmetic.class);
			shoot(context, "cape_tokyo", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.TokyoCapeCosmetic.class);
			shoot(context, "cape_stars", net.minecraft.client.CameraType.THIRD_PERSON_BACK, com.freedomclient.cosmetic.StarsCapeCosmetic.class);
			// Flores al andar.
			for (Class<?> trail : new Class<?>[] {com.freedomclient.cosmetic.FlowerStepsCosmetic.class, com.freedomclient.cosmetic.AbyssFlowersCosmetic.class,
					com.freedomclient.cosmetic.GhostBloomCosmetic.class}) {
				context.runOnClient(client -> {
					for (var module : FreedomClient.getModuleManager().getModules()) {
						if (module.getClass() == trail) module.setEnabled(true);
					}
					client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				});
				for (int i = 0; i < 16; i++) {
					context.runOnClient(client -> {
						var player = client.player;
						float yaw = player.getYRot() * net.minecraft.util.Mth.DEG_TO_RAD;
						player.setPos(player.getX() - net.minecraft.util.Mth.sin(yaw) * 0.2, player.getY(), player.getZ() + net.minecraft.util.Mth.cos(yaw) * 0.2);
					});
					context.waitTicks(1);
				}
				context.waitTicks(4);
				context.takeScreenshot(trail == com.freedomclient.cosmetic.FlowerStepsCosmetic.class ? "flower_steps"
						: trail == com.freedomclient.cosmetic.GhostBloomCosmetic.class ? "ghost_bloom" : "abyss_flowers");
				context.runOnClient(client -> {
					for (var module : FreedomClient.getModuleManager().getModules()) {
						if (module.getClass() == trail) module.setEnabled(false);
					}
				});
			}
			context.runOnClient(client -> {
				for (Class<?> type : defaults) cosmetic(type).setEnabled(true);
				client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			});

			// Visuals: cielo de atardecer FC.
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(VisualsModule.class), "Time", "FC Sunset"));
			context.waitTicks(10);
			context.takeScreenshot("visuals_sunset");
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(VisualsModule.class), "Time", "Server"));

			// NeoLyrics: la letra de prueba del diseño en el cielo, a mitad de la primera línea y al pasar a la segunda.
			context.runOnClient(client -> {
				for (String name : new String[]{"test.m4a", "test.webm"}) {
					try (java.io.InputStream in = MenuScreenshotTest.class.getResourceAsStream("/neolyrics/" + name)) {
						java.nio.file.Path file = java.nio.file.Files.createTempFile("neolyrics", name);
						java.nio.file.Files.copy(in, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
						FreedomClient.LOGGER.info("[neolyrics] decode {}: {}", name, com.freedomclient.music.LocalMusicPlayer.describe(file));
					} catch (Exception e) {
						FreedomClient.LOGGER.error("[neolyrics] decode {} failed", name, e);
					}
				}
				setMode(FreedomClient.getModuleManager().get(VisualsModule.class), "Time", "FC Sunset");
				client.player.setXRot(-12.0F);
				FreedomClient.getModuleManager().get(com.freedomclient.module.visual.NeoLyricsModule.class).setEnabled(true);
			});
			// Título al empezar; el cartel 3D de frente y, después de girarse, en perspectiva.
			neo(context, "title", 1.6);
			neo(context, "sign", 7.0);
			float[] signYaw = new float[1];
			context.runOnClient(client -> {
				signYaw[0] = client.player.getYRot();
				client.player.setYRot(signYaw[0] + 28.0F);
			});
			neo(context, "sign_side", 7.4);
			context.runOnClient(client -> client.player.setYRot(signYaw[0]));
			neo(context, "shatter", 9.55, "Disappear", "Shatter");
			neo(context, "floating", 7.0, "Layout", "Floating", "Font", "Handwritten", "3D depth", "false", "Disappear", "Rise");
			neo(context, "scattered", 7.0, "Layout", "Scattered", "Font", "Script", "Color", "Lilac");
			neo(context, "straight", 7.0, "Layout", "Straight", "Font", "Minecraft", "Color", "Karaoke", "3D depth", "true");
			neo(context, "fall", 9.6, "Layout", "3D sign", "Font", "Futuristic", "Color", "Rainbow", "Disappear", "Fall");
			// En cualquier sitio de lo que ves: dos líneas seguidas, cada una en un sitio distinto.
			neo(context, "random", 2.0, "Layout", "Floating", "Font", "Rounded", "Color", "Pink", "Disappear", "Rise", "Position", "Random in view");
			neo(context, "random_next", 7.0);
			neo(context, "random_change", 9.6);
			neo(context, "defaults", 7.0, "Layout", "3D sign", "Font", "Rounded", "Color", "White", "Disappear", "Rise", "Position", "Where you look");
			context.runOnClient(client -> {
				com.freedomclient.module.visual.NeoLyricsModule.forceForTest(null, 0);
				FreedomClient.getModuleManager().get(com.freedomclient.module.visual.NeoLyricsModule.class).setEnabled(false);
				setMode(FreedomClient.getModuleManager().get(VisualsModule.class), "Time", "Server");
				client.player.setXRot(0.0F);
			});

			// Hit Particles: plumas al golpear el soporte de armadura.
			context.runOnClient(client -> {
				for (var entity : client.level.entitiesForRendering()) {
					if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
						// Crítico con plumas, copos y calabazas a la vez para ver los tres tipos.
						HitParticlesModule hitParticles = FreedomClient.getModuleManager().get(HitParticlesModule.class);
						for (Setting<?> setting : hitParticles.getSettings()) {
							if (setting.getName().startsWith("Crit: ") && !setting.getName().endsWith("Neon")) {
								((com.freedomclient.setting.BooleanSetting) setting).set(true);
							}
						}
						hitParticles.spawn(entity, true);
					}
				}
			});
			context.waitTicks(4);
			context.takeScreenshot("hit_particles");
			// Partículas pixel 3D de cerca: un crítico con plumas, copos y calabazas alrededor del jugador (F5).
			context.runOnClient(client -> {
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				FreedomClient.getModuleManager().get(HitParticlesModule.class).spawn(client.player, true);
			});
			context.waitTicks(3);
			context.takeScreenshot("hit_particles_3d");
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

			// Aviso de poca vida a 2 corazones.
			singleplayer.getServer().runOnServer(server -> server.getPlayerList().getPlayers().forEach(player -> player.setHealth(4.0F)));
			context.waitTicks(20);
			context.takeScreenshot("low_health");
			singleplayer.getServer().runOnServer(server -> server.getPlayerList().getPlayers().forEach(player -> player.setHealth(20.0F)));
			context.waitTicks(10);

			// Vida por encima de 10 corazones: los corazones del nombre se apilan (x2, x3…).
			singleplayer.getServer().runOnServer(server -> server.getPlayerList().getPlayers().forEach(player -> {
				player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(60.0);
				player.setHealth(47.0F);
			}));
			context.runOnClient(client -> {
				setMode(FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.HealthIndicatorsModule.class), "Style", "Both");
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
			});
			context.waitTicks(10);
			context.takeScreenshot("health_stacked");
			singleplayer.getServer().runOnServer(server -> server.getPlayerList().getPlayers().forEach(player -> {
				player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20.0);
				player.setHealth(20.0F);
			}));
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.waitTicks(5);

			// Custom F3.
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_F3);
			context.waitTicks(10);
			context.takeScreenshot("custom_f3");
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_F3);
			context.waitTicks(5);

			// Menús de vanilla con el tema: pausa y opciones.
			context.setScreen(() -> new net.minecraft.client.gui.screens.PauseScreen(true));
			context.waitTicks(10);
			context.takeScreenshot("pause_themed");
			context.runOnClient(client -> client.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(client.screen, client.options)));
			context.waitTicks(10);
			context.takeScreenshot("options_themed");
			context.setScreen(() -> null);
			context.waitTicks(5);

			// Gap Counter: 12 manzanas de oro en la mano (primera persona y en la mano de otro jugador visto de frente).
			singleplayer.getServer().runCommand("item replace entity @a weapon.mainhand with golden_apple 12");
			context.waitTicks(10);
			context.takeScreenshot("gap_counter_hand");
			// Estilo calabaza (recarga los recursos) y el contador en la hotbar.
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.GapCounterModule.class), "Style", "Pumpkin"));
			context.waitTicks(3);
			context.waitFor(client -> client.getOverlay() == null, 20 * 60);
			context.waitTicks(10);
			context.takeScreenshot("gap_counter_pumpkin");
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.GapCounterModule.class), "Style", "Vanilla numbers"));
			context.waitTicks(3);
			context.waitFor(client -> client.getOverlay() == null, 20 * 60);
			context.waitTicks(5);
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(5);
			context.takeScreenshot("gap_counter_third_person");
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.openModule(FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.GapCounterModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_gapcounter");
			context.setScreen(() -> null);
			singleplayer.getServer().runCommand("item replace entity @a weapon.mainhand with diamond_sword[damage=1500]");
			context.waitTicks(5);

			// TotemPop: un tótem en la mano izquierda y un golpe mortal.
			singleplayer.getServer().runCommand("item replace entity @a weapon.offhand with totem_of_undying");
			context.waitTicks(2);
			singleplayer.getServer().runCommand("damage @p 60 minecraft:generic");
			context.waitTicks(6);
			context.takeScreenshot("totem_pop");
			context.waitTicks(40);

			// Target HUD con la cara de un mob: un gólem de hierro quieto delante y después un slime.
			singleplayer.getServer().runCommand("execute at @p run summon iron_golem ~ ~ ~3 {NoAI:1b,Tags:[\"target\"]}");
			context.waitTicks(10);
			context.takeScreenshot("target_hud_golem");
			singleplayer.getServer().runCommand("kill @e[tag=target]");
			singleplayer.getServer().runCommand("execute at @p run summon slime ~ ~ ~3 {NoAI:1b,Size:2,Tags:[\"target\"]}");
			context.runOnClient(client -> client.player.setXRot(22.0F));
			context.waitTicks(10);
			context.takeScreenshot("target_hud_slime");
			// Al vacío en vez de matarlo: un slime muerto se divide en slimes pequeños que saldrían en las otras capturas.
			singleplayer.getServer().runCommand("tp @e[tag=target] ~ -300 ~");
			context.runOnClient(client -> client.player.setXRot(0.0F));
			context.waitTicks(5);

			// Freecam: la cámara se va 4 bloques atrás y 2 arriba y mira al jugador, que se queda quieto.
			context.runOnClient(client -> {
				client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
				float yaw = client.player.getYRot();
				double rad = Math.toRadians(yaw);
				net.minecraft.world.phys.Vec3 back = new net.minecraft.world.phys.Vec3(Math.sin(rad) * 4.0, 2.0, -Math.cos(rad) * 4.0);
				com.freedomclient.module.utility.FreecamModule.startForTest(client, back, yaw, 25.0F);
			});
			context.waitTicks(5);
			context.takeScreenshot("freecam");
			context.runOnClient(com.freedomclient.module.utility.FreecamModule::stopForTest);
			// Custom Sky: mirando al cielo con los temas morado, atardecer y menta.
			for (String sky : new String[] {"Purple", "Sunset", "Mint"}) {
				context.runOnClient(client -> {
					var module = FreedomClient.getModuleManager().get(com.freedomclient.module.visual.CustomSkyModule.class);
					setMode(module, "Sky", sky);
					module.setEnabled(true);
					client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
					client.player.setXRot(-25.0F);
				});
				context.waitTicks(5);
				context.takeScreenshot("custom_sky_" + sky.toLowerCase(Locale.ROOT));
			}
			context.runOnClient(client -> {
				FreedomClient.getModuleManager().get(com.freedomclient.module.visual.CustomSkyModule.class).setEnabled(false);
				client.player.setXRot(0.0F);
			});

			// INV: inventario con los colores del tema y después con una imagen de fondo (un degradado generado).
			context.runOnClient(client -> FreedomClient.getModuleManager().get(com.freedomclient.module.visual.InvModule.class).setEnabled(true));
			context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
			context.waitTicks(5);
			context.takeScreenshot("inv_theme");
			context.setScreen(() -> null);
			context.runOnClient(client -> {
				try {
					java.nio.file.Path folder = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("freedomclient").resolve("inventory");
					java.nio.file.Files.createDirectories(folder);
					// Imagen apaisada (como una foto) con un círculo blanco y una cruz en el centro exacto y el borde rojo:
					// en la captura se ve si el centro de la imagen cae en el centro de la ventana.
					int iw = 320;
					int ih = 180;
					com.mojang.blaze3d.platform.NativeImage image = new com.mojang.blaze3d.platform.NativeImage(iw, ih, false);
					for (int y = 0; y < ih; y++) {
						for (int x = 0; x < iw; x++) {
							int color = 0xFF000000 | (40 + y / 2) << 16 | (20 + x / 3) << 8 | (120 + (x + y) / 8);
							double d = Math.hypot(x - iw / 2.0, y - ih / 2.0);
							if (Math.abs(d - 30) < 3 || Math.abs(x - iw / 2) < 2 || Math.abs(y - ih / 2) < 2) color = 0xFFFFFFFF;
							if (x < 6 || y < 6 || x >= iw - 6 || y >= ih - 6) color = 0xFFFF2020;
							image.setPixel(x, y, color);
						}
					}
					image.writeToFile(folder.resolve("background.png"));
					image.close();
				} catch (java.io.IOException e) {
					throw new RuntimeException(e);
				}
			});
			// Vuelve a leer la imagen recién escrita (ya se intentó cargar al abrir el inventario la primera vez).
			context.runOnClient(client -> {
				com.freedomclient.module.visual.InvModule inv = FreedomClient.getModuleManager().get(com.freedomclient.module.visual.InvModule.class);
				inv.reloadImage();
			});
			context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
			context.waitTicks(5);
			context.takeScreenshot("inv_image");
			context.setScreen(() -> null);
			// Modo Fit: la imagen entera y el hueco que sobra relleno con la misma imagen desenfocada.
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(com.freedomclient.module.visual.InvModule.class), "Image fit", "Fit"));
			context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
			context.waitTicks(5);
			context.takeScreenshot("inv_image_fit");
			context.setScreen(() -> null);
			context.runOnClient(client -> setMode(FreedomClient.getModuleManager().get(com.freedomclient.module.visual.InvModule.class), "Image fit", "Fill"));
			// Menú de paquetes de recursos: solo una entrada "FreedomClient".
			context.setScreen(() -> new net.minecraft.client.gui.screens.packs.PackSelectionScreen(
					net.minecraft.client.Minecraft.getInstance().getResourcePackRepository(), repository -> {
					}, net.minecraft.client.Minecraft.getInstance().getResourcePackDirectory(), net.minecraft.network.chat.Component.literal("Select Resource Packs")));
			context.waitTicks(10);
			context.takeScreenshot("resource_packs");
			context.setScreen(() -> null);
			textureEditor(context);

			// Ventanita para nombrar un waypoint nuevo.
			context.setScreen(() -> new com.freedomclient.waypoint.WaypointNameScreen(com.freedomclient.waypoint.WaypointStore.current().get(0)));
			context.waitTicks(5);
			context.takeScreenshot("waypoint_name");
			context.setScreen(() -> null);

			context.setScreen(() -> new HudEditorScreen(null));
			context.waitTicks(10);
			context.takeScreenshot("hud_editor");

			// Un mod favorito para ver la estrella (sale el primero de la lista).
			context.runOnClient(client -> FreedomClient.getModuleManager().get(ZoomModule.class).loadFavorite(true));
			// Carpetas de mods: una con tres mods para ver los chips de carpetas y el orden.
			context.runOnClient(client -> {
				com.freedomclient.ui.menu.ModFolders.create("PvP set");
				com.freedomclient.ui.menu.ModFolders.create("Visuals");
				for (String id : new String[] {"toggle_sprint", "zoom", "hitsounds"}) {
					com.freedomclient.ui.menu.ModFolders.toggle("PvP set", id);
				}
			});
			// Rendimiento del menú: FPS (en el log, "[perf]") con un borde animado puesto, en Mods, Cosmetics y con
			// el tema Red Devil, que es el que más dibuja.
			context.runOnClient(client -> cosmetic(com.freedomclient.cosmetic.border.ElectricBorderCosmetic.class).setEnabled(true));
			for (String perf : new String[] {"mods", "cosmetics", "mods_red_devil"}) {
				context.runOnClient(client -> {
					if (perf.equals("mods_red_devil")) com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.RED_DEVIL);
				});
				context.setScreen(() -> FreedomMenuScreen.forTab(perf.equals("cosmetics") ? FreedomMenuScreen.Tab.COSMETICS : FreedomMenuScreen.Tab.MODS));
				context.waitTicks(80);
				context.runOnClient(client -> FreedomClient.LOGGER.info("[perf] menu {} fps {}", perf, client.getFps()));
			}
			context.runOnClient(client -> {
				cosmetic(com.freedomclient.cosmetic.border.ElectricBorderCosmetic.class).setEnabled(false);
				com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.RED_SUNSET);
			});
			for (FreedomMenuScreen.Tab tab : FreedomMenuScreen.Tab.values()) {
				context.setScreen(() -> {
					FreedomMenuScreen screen = new FreedomMenuScreen();
					screen.setTab(tab);
					return screen;
				});
				context.waitTicks(10);
				context.takeScreenshot("menu_" + tab.name().toLowerCase(Locale.ROOT));
			}
			musicTab(context);
			// Cada tema con sus detalles (sol, nubes, estrellas, fuego, energía).
			for (com.freedomclient.ui.theme.ThemePreset preset : com.freedomclient.ui.theme.ThemePreset.values()) {
				context.runOnClient(client -> com.freedomclient.ui.theme.ThemeManager.setPreset(preset));
				context.setScreen(() -> {
					FreedomMenuScreen screen = new FreedomMenuScreen();
					screen.setTab(FreedomMenuScreen.Tab.MODS);
					return screen;
				});
				context.waitTicks(10);
				context.takeScreenshot("theme_" + preset.name().toLowerCase(Locale.ROOT));
			}
			context.runOnClient(client -> com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.RED_SUNSET));
			// Bordes de la sección Borders de Cosmetics en las tarjetas de mods.
			Class<?>[] borders = {com.freedomclient.cosmetic.border.ElectricBorderCosmetic.class,
					com.freedomclient.cosmetic.border.RainbowBorderCosmetic.class, com.freedomclient.cosmetic.border.SparkleBorderCosmetic.class};
			for (Class<?> border : borders) {
				context.runOnClient(client -> cosmetic(border).setEnabled(true));
				context.setScreen(() -> {
					FreedomMenuScreen screen = new FreedomMenuScreen();
					screen.setTab(FreedomMenuScreen.Tab.MODS);
					return screen;
				});
				context.waitTicks(10);
				context.takeScreenshot("border_" + border.getSimpleName().replace("BorderCosmetic", "").toLowerCase(Locale.ROOT));
			}
			context.runOnClient(client -> cosmetic(com.freedomclient.cosmetic.border.SparkleBorderCosmetic.class).setEnabled(false));
			// Pestaña Cosmetics con las fichas de secciones compactas.
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.setTab(FreedomMenuScreen.Tab.COSMETICS);
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_cosmetics_chips");
			// Tarjeta de Hades con su fondo propio (jardín de noche con espíritus).
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.setTab(FreedomMenuScreen.Tab.COSMETICS);
				screen.searchCosmetics("guitar");
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_cosmetics_hades");
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.setTab(FreedomMenuScreen.Tab.COSMETICS);
				screen.searchCosmetics("void");
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_cosmetics_void_keys");
			// Los cosméticos fantasmita en el menú, con los dos temas nuevos.
			for (com.freedomclient.ui.theme.ThemePreset ghostTheme : new com.freedomclient.ui.theme.ThemePreset[] {
					com.freedomclient.ui.theme.ThemePreset.PINK_GHOST, com.freedomclient.ui.theme.ThemePreset.NEON_ALLEY}) {
				context.runOnClient(client -> com.freedomclient.ui.theme.ThemeManager.setPreset(ghostTheme));
				context.setScreen(() -> {
					FreedomMenuScreen screen = new FreedomMenuScreen();
					screen.setTab(FreedomMenuScreen.Tab.COSMETICS);
					screen.searchCosmetics("ghost");
					return screen;
				});
				context.waitTicks(10);
				context.takeScreenshot("menu_cosmetics_ghost_" + ghostTheme.name().toLowerCase(Locale.ROOT));
			}
			context.runOnClient(client -> com.freedomclient.ui.theme.ThemeManager.setPreset(com.freedomclient.ui.theme.ThemePreset.RED_SUNSET));

			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.setTab(FreedomMenuScreen.Tab.MODS);
				screen.openModule(FreedomClient.getModuleManager().get(ZoomModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_zoom");
			// Vista previa en directo: ViewModel con la mano movida y girada; la ventana deja ver el juego a la derecha.
			context.runOnClient(client -> {
				Module viewModel = FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.ViewModelModule.class);
				viewModel.setEnabled(true);
				for (Setting<?> setting : viewModel.getSettings()) {
					if (setting instanceof com.freedomclient.setting.NumberSetting number) {
						if (number.getName().equals("Position X")) number.set(-0.35);
						if (number.getName().equals("Rotation Y")) number.set(30.0);
						if (number.getName().equals("Scale")) number.set(1.3);
					}
				}
			});
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.setTab(FreedomMenuScreen.Tab.MODS);
				screen.openModule(FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.ViewModelModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_viewmodel_live");
			context.runOnClient(client -> {
				Module viewModel = FreedomClient.getModuleManager().get(com.freedomclient.module.pvp.ViewModelModule.class);
				for (Setting<?> setting : viewModel.getSettings()) {
					if (setting instanceof com.freedomclient.setting.NumberSetting number) number.set(number.getDefault());
				}
				viewModel.setEnabled(false);
			});

			// Selector de opciones con todas a la vista (HitSounds).
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.openModule(FreedomClient.getModuleManager().get(HitSoundsModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_hitsounds");

			// Mira personalizada con el editor pixel visible.
			context.runOnClient(client -> {
				for (Setting<?> setting : FreedomClient.getModuleManager().get(BetterCrosshairModule.class).getSettings()) {
					if (setting instanceof ModeSetting mode && mode.getName().equals("Style")) mode.set("Custom");
				}
			});
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.openModule(FreedomClient.getModuleManager().get(BetterCrosshairModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_crosshair");
			context.setScreen(() -> null);
			context.waitTicks(5);
			context.takeScreenshot("crosshair_custom");

			// Custom Attack Indicator cargando justo después de atacar.
			context.runOnClient(client -> {
				FreedomClient.getModuleManager().get(AttackIndicatorModule.class).setEnabled(true);
				client.player.resetAttackStrengthTicker();
			});
			context.waitTicks(4);
			context.takeScreenshot("attack_indicator");
			context.runOnClient(client -> {
				setMode(FreedomClient.getModuleManager().get(AttackIndicatorModule.class), "Style", "Circle");
				client.player.resetAttackStrengthTicker();
			});
			context.waitTicks(4);
			context.takeScreenshot("attack_indicator_circle");

			// Block Outline: mirando al suelo, el bloque apuntado se tiñe del color elegido.
			context.runOnClient(client -> client.player.setXRot(55.0F));
			context.waitTicks(5);
			context.takeScreenshot("block_outline");
			context.runOnClient(client -> client.player.setXRot(0.0F));
			// Glass: una pared de cristal y otra de cristal tintado de azul, conectadas sin marcos entre bloques.
			singleplayer.getServer().runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 0");
			context.waitTicks(3);
			singleplayer.getServer().runCommand("execute at @a run fill ~-3 ~ ~4 ~-1 ~2 ~4 minecraft:glass");
			singleplayer.getServer().runCommand("execute at @a run fill ~1 ~ ~4 ~3 ~2 ~4 minecraft:light_blue_stained_glass");
			context.waitTicks(20);
			context.takeScreenshot("glass_connected");
			singleplayer.getServer().runCommand("execute at @a run fill ~-3 ~ ~4 ~3 ~2 ~4 minecraft:air");

			// Misma vista con la escala de interfaz 2, para ver la ventana compacta en pantallas grandes.
			context.runOnClient(client -> {
				client.options.guiScale().set(2);
				client.resizeDisplay();
			});
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.setTab(FreedomMenuScreen.Tab.MODS);
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_mods_guiscale2");

			// Sound Tweaks con la cuadrícula de mobs (gólem de hierro y slime silenciados) y la lista de waypoints.
			context.runOnClient(client -> {
				for (Setting<?> setting : FreedomClient.getModuleManager().get(com.freedomclient.module.utility.SoundTweaksModule.class).getSettings()) {
					if (setting instanceof com.freedomclient.setting.MobListSetting mobs) {
						mobs.toggle("iron_golem");
						mobs.toggle("slime");
					}
				}
			});
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.openModule(FreedomClient.getModuleManager().get(com.freedomclient.module.utility.SoundTweaksModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_soundtweaks");
			context.runOnClient(client -> client.screen.mouseScrolled(client.getWindow().getGuiScaledWidth() / 2.0,
					client.getWindow().getGuiScaledHeight() / 2.0, 0.0, -30.0));
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_soundtweaks_mobs");
			context.setScreen(() -> {
				FreedomMenuScreen screen = new FreedomMenuScreen();
				screen.openModule(FreedomClient.getModuleManager().get(com.freedomclient.waypoint.WaypointsModule.class));
				return screen;
			});
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_waypoints");
			context.runOnClient(client -> client.screen.mouseScrolled(client.getWindow().getGuiScaledWidth() / 2.0,
					client.getWindow().getGuiScaledHeight() / 2.0, 0.0, -30.0));
			context.waitTicks(10);
			context.takeScreenshot("menu_settings_waypoints_list");

			context.setScreen(() -> null);
			// Botón "Optimize video settings" del FPS Optimizer (vanilla + Sodium): no debe fallar.
			context.runOnClient(client -> com.freedomclient.performance.PerformanceSettings.apply(client));
			context.waitTicks(5);
			context.takeScreenshot("after_optimize");
		}
	}
}
