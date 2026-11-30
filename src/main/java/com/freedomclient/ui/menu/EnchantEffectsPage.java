package com.freedomclient.ui.menu;

import com.freedomclient.module.visual.GlintStyles;
import com.freedomclient.module.visual.VisualsModule;
import com.freedomclient.ui.Draw;
import com.freedomclient.ui.ScrollArea;
import com.freedomclient.ui.Ui;
import com.freedomclient.ui.theme.ThemeManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Packs → Enchant effects: los efectos y colores del brillo de encantamiento como si fueran paquetes, con una vista
 * previa grande al estilo de los vídeos de packs de PvP: tu jugador con armadura y espada encantadas, girando y
 * dando espadazos, sobre un fondo del color del efecto. Al pasar el ratón por un efecto se prueba al momento; al
 * hacer clic se queda puesto (Visuals → Glint color).
 */
public class EnchantEffectsPage implements MenuPage {
	private static final int BAR = 14;
	private static final int CARD = 40;
	private static final int GAP = 4;
	/** Cada cuánto se vuelve a sacar el estado del jugador de la vista previa. */
	private static final long REFRESH_MS = 400L;

	private enum Particles { NONE, PETALS, STARS, AURORA, FLAKES, SPARKS, BOLTS, VORTEX, BUBBLES, MOTES }

	/**
	 * Cómo se enseña cada efecto: título, una línea de descripción, el degradado del fondo de la vista previa, su
	 * color y lo que flota por el fondo.
	 */
	private record Style(String id, String title, String description, int top, int bottom, int accent, Particles particles) {
	}

	private static final List<Style> EFFECTS = List.of(
			new Style("Vanilla", "Default", "Minecraft's own purple glint.", 0xFF8DB6FF, 0xFFCFE0FF, 0xFFB98CFF, Particles.NONE),
			new Style("Blossom", "Blossom", "A soft pink glow with pixel cherry blossoms gently falling across your gear.", 0xFFFFB6DA, 0xFF4A1238,
					0xFFFF8CC8, Particles.PETALS),
			new Style("Night", "Night", "A night sky with twinkling stars, and shooting stars that leave a soft trail across your gear.", 0xFF141A4A, 0xFF03040C,
					0xFFA8B0FF, Particles.STARS),
			new Style("Aurora", "Aurora", "A curtain of green, cyan and violet light that never goes dark.", 0xFF0E4A4E, 0xFF170C30, 0xFF6CFFD0,
					Particles.AURORA),
			new Style("Frost", "Frost", "An icy enchant shimmer with twinkling frost and soft avalanches, and fine snow falling like rain across your gear.", 0xFFCDEBFF, 0xFF1B3A63, 0xFF9AD8FF,
					Particles.FLAKES),
			new Style("Ember", "Ember", "Flames climb up from the base of each piece, flicker and fall back.", 0xFFFF9B42, 0xFF350804, 0xFFFFA347, Particles.SPARKS),
			new Style("Storm", "Storm", "Soft blue glow; storm clouds circle your items throwing lightning, and your armor gets struck now and then.", 0xFF2E4466, 0xFF060A16, 0xFF6AE4FF,
					Particles.BOLTS),
			new Style("Void", "Void", "Purple with spinning edges; every few seconds a black hole pulls the glint into the center and lets it back out.",
					0xFF3A1460, 0xFF030008, 0xFFC27CFF, Particles.VORTEX),
			new Style("Toxic", "Toxic", "Your gear filled with sloshing radioactive goo: bubbles rise and pop, and toxic fumes drift up.", 0xFF2E5A12,
					0xFF050E02, 0xFF8CFF3A, Particles.BUBBLES));

	private static final List<Style> COLORS = List.of(
			color("Red", 0xFFFF4A5E), color("Gold", 0xFFFFC94A), color("Sky", 0xFF5AB4FF), color("Pink", 0xFFFF78D2),
			color("White", 0xFFF0F0FF), color("Purple", 0xFFAA5AFF), color("Green", 0xFF5AFF78));

	private static Style color(String name, int color) {
		return new Style(name, name, "A plain " + name.toLowerCase(java.util.Locale.ROOT) + " glint, like Minecraft's but recolored.",
				ThemeManager.mix(color, 0xFFFFFFFF, 0.35F), ThemeManager.mix(color, 0xFF000000, 0.8F), color, Particles.MOTES);
	}

	private final Runnable onClose;
	private final ScrollArea scroll = new ScrollArea();
	/** Efecto que se prueba aunque no haya ratón encima (para las pruebas), o null. */
	private String forcedPreview;

	// La armadura y la espada encantadas: solo se pueden crear con un mundo cargado (en 26.2 los objetos no tienen
	// sus datos hasta entonces), así que se crean al hacer falta y otra vez si cambia el mundo.
	private ItemStack helmet;
	private ItemStack chestplate;
	private ItemStack leggings;
	private ItemStack boots;
	private ItemStack sword;
	private Object itemsLevel;

	private AvatarRenderState state;
	private long stateTime;

	public EnchantEffectsPage(Runnable onClose) {
		this.onClose = onClose;
	}

	/** Prepara la armadura y la espada si hay un mundo; devuelve si están. */
	private boolean items() {
		Object level = Minecraft.getInstance().level;
		if (level == null) return false;
		if (level != itemsLevel) {
			helmet = glinting(Items.NETHERITE_HELMET);
			chestplate = glinting(Items.NETHERITE_CHESTPLATE);
			leggings = glinting(Items.NETHERITE_LEGGINGS);
			boots = glinting(Items.NETHERITE_BOOTS);
			sword = glinting(Items.NETHERITE_SWORD);
			itemsLevel = level;
			state = null;
		}
		return true;
	}

	/** Un objeto con el brillo de encantamiento sin tener encantamientos. */
	private static ItemStack glinting(Item item) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		return stack;
	}

	private static Style style(String id) {
		for (Style style : EFFECTS) if (style.id.equals(id)) return style;
		for (Style style : COLORS) if (style.id.equals(id)) return style;
		return EFFECTS.get(0);
	}

	// ------------------------------------------------------------------ dibujo

	@Override
	public void render(Ui ui, int x, int y, int w, int h) {
		String chosen = VisualsModule.glintColor();
		String hovered = null;

		int left = button(ui, "< Packs", x, y, false, this::close) + 8;
		ui.g.drawString(ui.font, "Enchant effects", left, y + 3, ThemeManager.text(), false);
		rightButton(ui, "Done", x + w, y, true, this::close);

		int top = y + BAR + 6;
		int bodyH = h - BAR - 6;
		int listW = Math.max(150, Math.min(230, w * 34 / 100));

		// Lista: los efectos arriba y los colores lisos debajo, como entradas de paquetes.
		int offset = scroll.begin(ui, x, top, listW, bodyH);
		int cursor = top - offset;
		cursor = section(ui, "Effects", x, cursor);
		for (Style style : EFFECTS) {
			if (renderCard(ui, style, x, cursor, listW, top, bodyH, chosen)) hovered = style.id;
			cursor += CARD + GAP;
		}
		cursor += 4;
		cursor = section(ui, "Colors", x, cursor);
		for (Style style : COLORS) {
			if (renderCard(ui, style, x, cursor, listW, top, bodyH, chosen)) hovered = style.id;
			cursor += CARD + GAP;
		}
		scroll.end(ui, x, top, listW, bodyH, cursor + offset - top);

		// El que se prueba: el de debajo del ratón, o el puesto.
		String showing = hovered != null ? hovered : forcedPreview != null ? forcedPreview : chosen;
		GlintStyles.preview(showing.equals(chosen) ? null : showing);
		int px = x + listW + 10;
		renderPreview(ui, style(showing), showing.equals(chosen), px, top, x + w - px, bodyH);
	}

	private int section(Ui ui, String title, int x, int y) {
		ui.g.drawString(ui.font, title, x + 2, y + 2, ThemeManager.textMuted(), false);
		return y + 13;
	}

	/** Tarjeta de un efecto; devuelve si el ratón está encima. */
	private boolean renderCard(Ui ui, Style style, int x, int y, int w, int clipY, int clipH, String chosen) {
		if (y + CARD < clipY || y > clipY + clipH) return false;
		boolean on = style.id.equals(chosen);
		boolean hovered = ui.hovered(x, y, w, CARD);
		float hover = ui.animate("glint:" + style.id, hovered ? 1.0F : 0.0F);
		int base = on ? ThemeManager.mix(ThemeManager.card(), ThemeManager.accent(), 0.22F) : ThemeManager.card();
		int fill = ThemeManager.mix(base, ThemeManager.cardHover(), hover * 0.6F);
		int border = on ? ThemeManager.accent() : ThemeManager.mix(ThemeManager.mix(ThemeManager.border(), ThemeManager.card(), 0.45F), ThemeManager.highlight(), hover);
		Draw.bevelPanel(ui.g, x, y, w, CARD, fill, border);
		if (on) ui.g.renderOutline(x + 2, y + 2, w - 4, CARD - 4, ThemeManager.withAlpha(ThemeManager.accent(), 0.45F));

		icon(ui, style, x + 4, y + 4, 32);
		int textX = x + 42;
		int textW = w - (textX - x) - (on ? 26 : 6);
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(style.title, textW), textX, y + 5, ThemeManager.text(), false);
		List<String> lines = wrap(ui, style.description, textW, 2);
		for (int i = 0; i < lines.size(); i++) ui.g.drawString(ui.font, lines.get(i), textX, y + 16 + i * 10, ThemeManager.textMuted(), false);
		if (on) ui.g.drawString(ui.font, "On", x + w - 20, y + 5, ThemeManager.accent(), false);

		ui.click(x, y, w, CARD, (mx, my, b) -> {
			VisualsModule.selectGlint(style.id);
			ui.playClick();
			return true;
		});
		return hovered;
	}

	/** Icono de un efecto: un trozo de su textura (la luz sobre negro), o el libro encantado para el de Minecraft. */
	private static void icon(Ui ui, Style style, int x, int y, int size) {
		ui.g.fill(x, y, x + size, y + size, 0xFF0B0B10);
		if (style.id.equals("Vanilla")) {
			Identifier book = Identifier.withDefaultNamespace("textures/item/enchanted_book.png");
			ui.g.blit(RenderPipelines.GUI_TEXTURED, book, x, y, 0.0F, 0.0F, size, size, 16, 16, 16, 16);
			return;
		}
		int texture = GlintStyles.TEXTURE_SIZE;
		ui.g.blit(RenderPipelines.GUI_TEXTURED, GlintStyles.texture(style.id, false), x, y, 0.0F, 0.0F, size, size, texture, texture, texture, texture);
	}

	// ------------------------------------------------------------------ vista previa

	private void renderPreview(Ui ui, Style style, boolean chosen, int x, int y, int w, int h) {
		Draw.panel(ui.g, x - 1, y - 1, w + 2, h + 2, ThemeManager.border(), ThemeManager.border());
		ui.pushClip(x, y, w, h);
		ui.g.fillGradient(x, y, x + w, y + h, style.top, style.bottom);
		// Un horizonte suave a dos tercios, como las nubes de los vídeos.
		int horizon = y + h * 2 / 3;
		ui.g.fillGradient(x, horizon - h / 6, x + w, horizon, 0x00FFFFFF, ThemeManager.withAlpha(style.accent, 0.18F));
		ui.g.fillGradient(x, horizon, x + w, y + h, ThemeManager.withAlpha(style.accent, 0.18F), 0x00000000);
		particles(ui, style, x, y, w, h);

		// Arriba, la entrada del "paquete" y el nombre entre comillas.
		int cardW = Math.min(230, w - 20);
		int cardX = x + (w - cardW) / 2;
		int cardY = y + 10;
		ui.g.fill(cardX, cardY, cardX + cardW, cardY + 34, 0xC0303A4C);
		ui.g.renderOutline(cardX, cardY, cardW, 34, 0x80FFFFFF);
		icon(ui, style, cardX + 3, cardY + 3, 28);
		int tx = cardX + 35;
		int tw = cardW - 39;
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth(style.title + (style.id.equals("Vanilla") ? "" : ".zip"), tw), tx, cardY + 4, 0xFFFFFFFF, true);
		ui.g.drawString(ui.font, ui.font.plainSubstrByWidth("FreedomClient enchant effect", tw), tx, cardY + 14, style.accent, true);
		ui.g.drawString(ui.font, wrap(ui, style.description, tw, 1).get(0), tx, cardY + 24, 0xFFC8C8D0, false);

		Component caption = Component.literal("\"" + style.title + "\"").withStyle(ChatFormatting.ITALIC, ChatFormatting.BOLD);
		float captionScale = w >= 260 ? 2.0F : 1.5F;
		int captionW = ui.font.width(caption);
		ui.g.pose().pushMatrix();
		ui.g.pose().translate(x + w / 2.0F - captionW * captionScale / 2.0F, cardY + 42);
		ui.g.pose().scale(captionScale, captionScale);
		ui.g.drawString(ui.font, caption, 0, 0, 0xFFFFFFFF, true);
		ui.g.pose().popMatrix();

		int modelTop = cardY + 42 + Math.round(10 * captionScale) + 6;
		int modelBottom = y + h - 18;
		boolean world = items();
		if (!world || !renderPlayer(ui, x, modelTop, x + w, modelBottom)) {
			if (world) renderItems(ui, x, modelTop, w, modelBottom - modelTop);
			else renderSwatch(ui, style, x, modelTop, w, modelBottom - modelTop);
		}

		String hint = !world ? "Join a world to see it on your armor and sword"
				: chosen ? "In use · hover another one to try it" : "Trying it · click it to use it";
		int hw = ui.font.width(hint);
		ui.g.drawString(ui.font, hint, x + (w - hw) / 2, y + h - 13, 0xFFFFFFFF, true);
		ui.popClip();
	}

	/** Tu jugador con armadura de netherite y espada encantadas, girando y dando un espadazo de vez en cuando. */
	private boolean renderPlayer(Ui ui, int x0, int y0, int x1, int y1) {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;
		if (player == null || y1 - y0 < 40) return false;
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		long now = System.currentTimeMillis();
		if (state == null || now - stateTime > REFRESH_MS) {
			AvatarRenderer<AbstractClientPlayer> renderer = client.getEntityRenderDispatcher().getPlayerRenderer(player);
			AvatarRenderState fresh = renderer.createRenderState(player, partialTick);
			fresh.yRot = 0.0F;
			fresh.xRot = 0.0F;
			fresh.boundingBoxWidth /= fresh.scale;
			fresh.boundingBoxHeight /= fresh.scale;
			fresh.scale = 1.0F;
			fresh.lightCoords = 0xF000F0;
			fresh.isCrouching = false;
			fresh.isUsingItem = false;
			fresh.isFallFlying = false;
			fresh.isVisuallySwimming = false;
			fresh.isPassenger = false;
			fresh.headEquipment = helmet;
			fresh.chestEquipment = chestplate;
			fresh.legsEquipment = leggings;
			fresh.feetEquipment = boots;
			fresh.mainArm = HumanoidArm.RIGHT;
			fresh.rightHandItemStack = sword;
			client.getItemModelResolver().updateForLiving(fresh.rightHandItemState, sword, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, player);
			fresh.leftHandItemStack = ItemStack.EMPTY;
			client.getItemModelResolver().updateForLiving(fresh.leftHandItemState, ItemStack.EMPTY, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, player);
			fresh.rightArmPose = HumanoidModel.ArmPose.ITEM;
			fresh.leftArmPose = HumanoidModel.ArmPose.EMPTY;
			state = fresh;
			stateTime = now;
		}
		state.ageInTicks = player.tickCount + partialTick;
		// Gira de un lado a otro enseñando el frente, y cada poco da un espadazo.
		double seconds = now % 1_000_000L / 1000.0;
		state.bodyRot = 180.0F + (float) Math.sin(seconds * 0.7) * 38.0F;
		double swing = seconds % 2.6;
		state.attackArm = HumanoidArm.RIGHT;
		state.attackTime = swing < 0.32 ? (float) (swing / 0.32) : 0.0F;

		int boxH = y1 - y0;
		float scale = boxH / 1.9F * 0.92F;
		Quaternionf camera = new Quaternionf().rotateX(6.0F * (float) (Math.PI / 180.0));
		Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI).mul(camera);
		ui.g.submitEntityRenderState(state, scale, new Vector3f(0.0F, 1.0F, 0.0F), rotation, camera, x0, y0, x1, y1);
		return true;
	}

	/**
	 * Sin mundo no hay jugador ni objetos: la luz del efecto en grande, pasando como pasa por la armadura (la textura
	 * se repite a mano, con dos trozos, porque al dibujarla en la interfaz no se repite sola).
	 */
	private static void renderSwatch(Ui ui, Style style, int x, int y, int w, int h) {
		int size = Math.max(32, Math.min(w - 40, h - 10));
		int sx = x + (w - size) / 2;
		int sy = y + (h - size) / 2;
		Draw.panel(ui.g, sx - 2, sy - 2, size + 4, size + 4, 0xFF000000, ThemeManager.withAlpha(style.accent, 0.8F));
		Identifier texture = style.id.equals("Vanilla") ? Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png")
				: GlintStyles.texture(style.id, false);
		// En unidades de 256 por textura, para no depender de su tamaño de verdad.
		double speed = GlintStyles.animated(style.id) ? 0.18 : 0.08;
		int split = (int) Math.round((System.currentTimeMillis() % 1_000_000L / 1000.0 * speed % 1.0) * size);
		int topH = size - split;
		float vSplit = 256.0F * split / size;
		if (topH > 0) ui.g.blit(RenderPipelines.GUI_TEXTURED, texture, sx, sy, 0.0F, vSplit, size, topH, 256, Math.max(1, Math.round(256.0F - vSplit)), 256, 256);
		if (split > 0) ui.g.blit(RenderPipelines.GUI_TEXTURED, texture, sx, sy + topH, 0.0F, 0.0F, size, split, 256, Math.max(1, Math.round(vSplit)), 256, 256);
	}

	/** Con mundo pero sin sitio para el jugador: la espada en grande y la armadura debajo. */
	private void renderItems(Ui ui, int x, int y, int w, int h) {
		float big = Math.max(2.0F, Math.min(6.0F, Math.min(w, h * 0.62F) / 16.0F * 0.8F));
		float bob = (float) Math.sin(System.currentTimeMillis() % 100_000L / 600.0) * 3.0F;
		item(ui, sword, x + w / 2.0F, y + h * 0.36F + bob, big);
		float small = Math.max(1.5F, big * 0.45F);
		ItemStack[] armor = {helmet, chestplate, leggings, boots};
		float step = 16.0F * small + 6.0F;
		float startX = x + w / 2.0F - step * 1.5F;
		for (int i = 0; i < armor.length; i++) item(ui, armor[i], startX + i * step, y + h * 0.82F, small);
	}

	private static void item(Ui ui, ItemStack stack, float centerX, float centerY, float scale) {
		ui.g.pose().pushMatrix();
		ui.g.pose().translate(centerX - 8.0F * scale, centerY - 8.0F * scale);
		ui.g.pose().scale(scale, scale);
		ui.g.renderItem(stack, 0, 0);
		ui.g.pose().popMatrix();
	}

	/** Lo que flota por el fondo de cada efecto: pétalos, estrellas, copos, chispas... */
	private static void particles(Ui ui, Style style, int x, int y, int w, int h) {
		if (style.particles == Particles.NONE) return;
		double t = System.currentTimeMillis() % 1_000_000L / 1000.0;
		int count = Math.max(18, w * h / 1800);
		for (int i = 0; i < count; i++) {
			double r1 = hash(i * 3 + 1);
			double r2 = hash(i * 3 + 2);
			double r3 = hash(i * 3 + 3);
			double px = r1;
			double py = r2;
			int size = 1 + (int) (r3 * 2.0);
			float alpha = 0.55F;
			int color = style.accent;
			switch (style.particles) {
				case PETALS -> {
					py = fract(r2 - t * (0.025 + r3 * 0.03));
					px = fract(r1 + Math.sin(t * 0.8 + i) * 0.015);
					color = r3 > 0.5 ? 0xFFFFC2E2 : 0xFFFF8CC8;
					size = 2;
				}
				case STARS -> {
					alpha = 0.25F + 0.75F * (float) Math.max(0.0, Math.sin(t * (1.0 + r3 * 2.0) + i * 1.7));
					color = r3 > 0.7 ? style.accent : 0xFFFFFFFF;
					size = r3 > 0.85 ? 2 : 1;
				}
				case AURORA -> {
					py = fract(r2 - t * 0.012);
					px = fract(r1 + Math.sin(t * 0.3 + r2 * 6.0) * 0.03);
					color = ThemeManager.mix(0xFF6CFFD0, 0xFFB27CFF, (float) r3);
					alpha = 0.4F;
				}
				case FLAKES -> {
					// Nieve menuda que cae deprisa, como lluvia.
					py = fract(r2 + t * (0.1 + r3 * 0.08));
					px = fract(r1 + Math.sin(t * 0.9 + i) * 0.006);
					color = 0xFFFFFFFF;
					alpha = 0.45F + 0.35F * (float) r3;
					size = r3 > 0.85 ? 2 : 1;
				}
				case SPARKS -> {
					py = fract(r2 - t * (0.08 + r3 * 0.1));
					px = fract(r1 + Math.sin(t * 2.0 + i) * 0.008);
					color = r3 > 0.5 ? 0xFFFFD27A : 0xFFFF7A2E;
					alpha = (float) (0.3 + 0.7 * (1.0 - fract(r2 - t * (0.08 + r3 * 0.1))));
					size = 1;
				}
				case BOLTS -> {
					py = fract(r2 - t * 0.02);
					alpha = 0.35F;
				}
				case VORTEX -> {
					// Motas que dan vueltas hacia el centro y desaparecen en él.
					double life = fract(r2 + t * (0.12 + r3 * 0.1));
					double radius = 0.55 * (1.0 - life);
					double angle = r1 * Math.PI * 2.0 + life * 5.0;
					px = 0.5 + Math.cos(angle) * radius;
					py = 0.42 + Math.sin(angle) * radius * 0.8;
					color = r3 > 0.6 ? 0xFFE2B8FF : style.accent;
					alpha = (float) (0.15 + 0.6 * (1.0 - life));
					size = r3 > 0.8 ? 2 : 1;
				}
				case BUBBLES -> {
					py = fract(r2 - t * (0.03 + r3 * 0.04));
					px = fract(r1 + Math.sin(t * 1.4 + i) * 0.01);
					color = r3 > 0.5 ? 0xFFC8FF8A : style.accent;
					alpha = 0.6F;
					size = r3 > 0.7 ? 3 : 2;
				}
				case MOTES -> {
					py = fract(r2 - t * (0.015 + r3 * 0.02));
					alpha = 0.35F;
				}
				default -> {
				}
			}
			int sx = x + (int) (px * w);
			int sy = y + (int) (py * h);
			ui.g.fill(sx, sy, sx + size, sy + size, ThemeManager.withAlpha(color, alpha));
		}
		if (style.particles == Particles.BOLTS) {
			// Un relámpago que ilumina el cielo de vez en cuando.
			double flash = t % 3.7;
			if (flash < 0.12) ui.g.fill(x, y, x + w, y + h, ThemeManager.withAlpha(0xFFBFF4FF, (float) (0.22 * (1.0 - flash / 0.12))));
		}
	}

	private static double hash(int n) {
		long v = n * 0x9E3779B97F4A7C15L;
		v ^= v >>> 31;
		v *= 0xBF58476D1CE4E5B9L;
		v ^= v >>> 29;
		return (v >>> 11) / (double) (1L << 53);
	}

	private static double fract(double value) {
		return value - Math.floor(value);
	}

	// ------------------------------------------------------------------ para las pruebas

	/** Prueba un efecto como si el ratón estuviera encima (null para dejarlo). */
	public void tryStyle(String style) {
		forcedPreview = style;
	}

	// ------------------------------------------------------------------ salir

	@Override
	public boolean keyPressed(int key, boolean control) {
		if (key == GLFW.GLFW_KEY_ESCAPE) {
			close();
			return true;
		}
		return false;
	}

	@Override
	public void closed() {
		GlintStyles.preview(null);
	}

	private void close() {
		GlintStyles.preview(null);
		onClose.run();
	}

	// ------------------------------------------------------------------ botones

	private static int button(Ui ui, String label, int x, int y, boolean primary, Runnable action) {
		int width = ui.font.width(label) + 12;
		boolean hovered = ui.hovered(x, y, width, BAR);
		int fill = primary ? (hovered ? ThemeManager.highlight() : ThemeManager.accent()) : hovered ? ThemeManager.cardHover() : ThemeManager.card();
		Draw.bevelPanel(ui.g, x, y, width, BAR, fill, primary ? ThemeManager.accent() : ThemeManager.border());
		ui.g.drawString(ui.font, label, x + 6, y + 3, primary ? ThemeManager.onAccent() : ThemeManager.text(), false);
		ui.click(x, y, width, BAR, (mx, my, b) -> {
			action.run();
			ui.playClick();
			return true;
		});
		return x + width;
	}

	private static void rightButton(Ui ui, String label, int right, int y, boolean primary, Runnable action) {
		button(ui, label, right - ui.font.width(label) - 12, y, primary, action);
	}

	/** Parte el texto en líneas de ese ancho; si no cabe en {@code maxLines}, la última acaba en "...". */
	private static List<String> wrap(Ui ui, String text, int width, int maxLines) {
		List<String> lines = new java.util.ArrayList<>();
		String rest = text.trim();
		while (!rest.isEmpty() && lines.size() < maxLines) {
			String line = ui.font.plainSubstrByWidth(rest, width);
			if (line.length() < rest.length()) {
				int space = line.lastIndexOf(' ');
				if (space > 0) line = line.substring(0, space);
			}
			if (line.isEmpty()) break;
			rest = rest.substring(line.length()).trim();
			if (lines.size() == maxLines - 1 && !rest.isEmpty()) {
				line = ui.font.plainSubstrByWidth(line + " " + rest, width - ui.font.width("...")).trim() + "...";
			}
			lines.add(line);
		}
		return lines;
	}
}
