package com.freedomclient.pack;

import com.freedomclient.FreedomClient;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Fusión de varios paquetes en uno nuevo (Packs → Merge): de cada cosa (textura o sonido) se coge la versión del
 * paquete que se haya elegido, con su modelo si lo tiene (espadas 3D, bloques con forma propia...), y se escribe todo
 * en un paquete nuevo con su nombre y su icono. Cada textura se queda en la resolución que tenía.
 */
public final class PackMerge {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** Hasta dónde se siguen los modelos que tiran de otros modelos (por si alguno se llama a sí mismo). */
	private static final int MAX_DEPTH = 8;

	private PackMerge() {
	}

	/**
	 * Los archivos que hay que escribir y de qué paquete sale cada uno: lo elegido y, con cada textura, su modelo y lo
	 * que use ese modelo (otros modelos y texturas del mismo paquete). Si dos cosas traen el mismo archivo, manda lo
	 * elegido a mano sobre lo que viene con un modelo.
	 *
	 * @param picks cada cosa elegida y el número del paquete del que sale
	 */
	public static Map<Identifier, Integer> plan(List<PackResources> packs, Map<Identifier, Integer> picks) {
		Map<Identifier, Integer> files = new LinkedHashMap<>();
		for (Map.Entry<Identifier, Integer> pick : picks.entrySet()) {
			PackResources pack = packs.get(pick.getValue());
			Set<Identifier> extra = new HashSet<>();
			companions(pack, pick.getKey(), extra);
			for (Identifier id : extra) files.putIfAbsent(id, pick.getValue());
		}
		files.putAll(picks);
		return files;
	}

	/** El modelo (y lo que este use) de una textura en ese paquete, si el paquete lo tiene. */
	static void companions(PackResources pack, Identifier texture, Set<Identifier> out) {
		String path = texture.getPath();
		if (!path.startsWith("textures/") || !path.endsWith(".png")) return;
		String stem = path.substring("textures/".length(), path.length() - ".png".length());
		String ns = texture.getNamespace();
		List<String> candidates = new ArrayList<>();
		if (stem.startsWith("item/") || stem.startsWith("block/")) {
			String name = stem.substring(stem.indexOf('/') + 1);
			candidates.add("models/" + stem + ".json");
			candidates.add("items/" + name + ".json");
			if (stem.startsWith("block/")) {
				candidates.add("blockstates/" + name + ".json");
				candidates.add("models/item/" + name + ".json");
			}
		} else if (stem.startsWith("entity/equipment/")) {
			// Armaduras (1.21.2 en adelante): equipment/<material>.json dice qué texturas usa cada capa.
			candidates.add("equipment/" + stem.substring(stem.lastIndexOf('/') + 1) + ".json");
		}
		for (String candidate : candidates) {
			Identifier id = Identifier.fromNamespaceAndPath(ns, candidate);
			if (has(pack, id) && out.add(id)) follow(pack, id, out, 0);
		}
	}

	/** Sigue un .json de modelo, de objeto o de estados de bloque: sus "parent", "model" y "textures". */
	private static void follow(PackResources pack, Identifier json, Set<Identifier> out, int depth) {
		if (depth > MAX_DEPTH) return;
		JsonElement root;
		try (InputStream input = open(pack, json)) {
			if (input == null) return;
			root = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8));
		} catch (Exception e) {
			return;
		}
		List<Identifier> found = new ArrayList<>();
		walk(root, json.getNamespace(), found);
		for (Identifier id : found) {
			if (!has(pack, id) || !out.add(id)) continue;
			if (id.getPath().endsWith(".json")) follow(pack, id, out, depth + 1);
		}
	}

	private static void walk(JsonElement element, String namespace, List<Identifier> found) {
		if (element.isJsonArray()) {
			for (JsonElement child : element.getAsJsonArray()) walk(child, namespace, found);
			return;
		}
		if (!element.isJsonObject()) return;
		for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
			String key = entry.getKey();
			JsonElement value = entry.getValue();
			if ((key.equals("parent") || key.equals("model")) && value.isJsonPrimitive()) {
				Identifier id = reference(value.getAsString(), namespace, "models/", ".json");
				if (id != null) found.add(id);
			} else if (key.equals("textures") && value.isJsonObject()) {
				for (Map.Entry<String, JsonElement> texture : value.getAsJsonObject().entrySet()) {
					if (!texture.getValue().isJsonPrimitive()) continue;
					Identifier id = reference(texture.getValue().getAsString(), namespace, "textures/", ".png");
					if (id != null) found.add(id);
				}
			} else if (key.equals("texture") && value.isJsonPrimitive()) {
				Identifier id = reference(value.getAsString(), namespace, "textures/", ".png");
				if (id != null) found.add(id);
			} else {
				walk(value, namespace, found);
			}
		}
	}

	/** "minecraft:item/sword" o "item/sword" → assets/minecraft/<carpeta>item/sword<extensión>; null si no vale. */
	private static Identifier reference(String text, String namespace, String folder, String extension) {
		if (text.isEmpty() || text.startsWith("#") || text.startsWith("builtin/") || text.startsWith("minecraft:builtin/")) return null;
		int colon = text.indexOf(':');
		String ns = colon >= 0 ? text.substring(0, colon) : "minecraft";
		String path = colon >= 0 ? text.substring(colon + 1) : text;
		if (ns.isEmpty()) ns = namespace;
		return Identifier.tryBuild(ns, folder + path + extension);
	}

	private static boolean has(PackResources pack, Identifier id) {
		return pack.getResource(PackType.CLIENT_RESOURCES, id) != null;
	}

	private static InputStream open(PackResources pack, Identifier id) throws IOException {
		IoSupplier<InputStream> supplier = pack.getResource(PackType.CLIENT_RESOURCES, id);
		return supplier == null ? null : supplier.get();
	}

	// ------------------------------------------------------------------ escribir

	/** Icono del paquete nuevo: el pack.png de un paquete o una textura de uno (null el índice: ninguno). */
	public record Icon(Integer pack, Identifier texture) {
	}

	/**
	 * Escribe el paquete: en {@code existing} si ya se hizo antes (lo de dentro se cambia entero por lo nuevo) o en
	 * una carpeta nueva con ese nombre. Devuelve la carpeta.
	 *
	 * @param names   nombre de cada paquete (para la descripción)
	 * @param done    cuántos archivos van escritos (para la barra)
	 */
	public static Path write(Path existing, String name, List<PackResources> packs, List<String> names, Map<Identifier, Integer> files, Icon icon,
			AtomicInteger done) throws IOException {
		Path folder = existing != null && Files.isDirectory(existing) ? existing
				: PackFiles.freeFolder(Minecraft.getInstance().getResourcePackDirectory(), name);
		Files.createDirectories(folder);
		deleteTree(folder.resolve("assets"));
		for (Map.Entry<Identifier, Integer> file : files.entrySet()) {
			try {
				PackFiles.copy(packs.get(file.getValue()), file.getKey(), folder, 1, 1, false);
			} catch (IOException e) {
				FreedomClient.LOGGER.warn("Merge: could not copy {}", file.getKey(), e);
			}
			done.incrementAndGet();
		}
		mergeSounds(folder, packs, files);
		String description = "Merged with FreedomClient: " + String.join(" + ", names);
		String meta = "{\n\t\"pack\": {\n\t\t\"description\": " + GSON.toJson(description) + ",\n" + PackFiles.packFormatJson() + "\n\t}\n}\n";
		Files.writeString(folder.resolve("pack.mcmeta"), meta, StandardCharsets.UTF_8);
		writeIcon(folder, packs, icon);
		return folder;
	}

	/**
	 * Si se han cogido sonidos de un paquete que trae su propio sounds.json (sonidos nuevos o cambiados de sitio), se
	 * juntan los de esos paquetes: si dos dicen algo del mismo sonido, manda el de más arriba en la lista.
	 */
	private static void mergeSounds(Path folder, List<PackResources> packs, Map<Identifier, Integer> files) throws IOException {
		Map<String, Set<Integer>> byNamespace = new LinkedHashMap<>();
		for (Map.Entry<Identifier, Integer> file : files.entrySet()) {
			if (file.getKey().getPath().endsWith(".ogg")) byNamespace.computeIfAbsent(file.getKey().getNamespace(), k -> new HashSet<>()).add(file.getValue());
		}
		for (Map.Entry<String, Set<Integer>> entry : byNamespace.entrySet()) {
			JsonObject merged = new JsonObject();
			List<Integer> order = new ArrayList<>(entry.getValue());
			order.sort(Comparator.reverseOrder());
			for (int index : order) {
				try (InputStream input = open(packs.get(index), Identifier.fromNamespaceAndPath(entry.getKey(), "sounds.json"))) {
					if (input == null) continue;
					JsonElement json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8));
					if (json.isJsonObject()) json.getAsJsonObject().entrySet().forEach(e -> merged.add(e.getKey(), e.getValue()));
				} catch (Exception e) {
					FreedomClient.LOGGER.warn("Merge: could not read the sounds.json of pack {}", index, e);
				}
			}
			if (merged.size() == 0) continue;
			Path file = folder.resolve("assets").resolve(entry.getKey()).resolve("sounds.json");
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(merged), StandardCharsets.UTF_8);
		}
	}

	/** pack.png: el del paquete elegido, o la textura elegida en grande (sin suavizar, su primer cuadro si es animada). */
	private static void writeIcon(Path folder, List<PackResources> packs, Icon icon) throws IOException {
		Path file = folder.resolve("pack.png");
		Files.deleteIfExists(file);
		if (icon == null || icon.pack() == null || icon.pack() < 0 || icon.pack() >= packs.size()) return;
		PackResources pack = packs.get(icon.pack());
		IoSupplier<InputStream> supplier = icon.texture() == null ? pack.getRootResource("pack.png")
				: pack.getResource(PackType.CLIENT_RESOURCES, icon.texture());
		if (supplier == null) return;
		try (InputStream input = supplier.get(); NativeImage image = NativeImage.read(input)) {
			int w = image.getWidth();
			int h = image.getHeight() > w && image.getHeight() % w == 0 ? w : image.getHeight();
			int scale = Math.max(1, Math.min(16, (int) Math.ceil(128.0 / Math.max(w, h))));
			if (icon.texture() == null) scale = 1;
			try (NativeImage out = new NativeImage(w * scale, h * scale, true)) {
				for (int y = 0; y < h * scale; y++) {
					for (int x = 0; x < w * scale; x++) out.setPixel(x, y, image.getPixel(x / scale, y / scale));
				}
				out.writeToFile(file);
			}
		}
	}

	private static void deleteTree(Path root) throws IOException {
		if (!Files.exists(root)) return;
		try (Stream<Path> walk = Files.walk(root)) {
			for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
		}
	}
}
