package com.freedomclient.pack;

import com.freedomclient.FreedomClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Archivos de los paquetes de texturas del jugador para el editor de texturas: dónde está cada uno, su resolución,
 * descomprimir un .zip para poder editarlo, crear uno nuevo y guardar texturas en él.
 */
public final class PackFiles {
	private PackFiles() {
	}

	/** Carpeta o .zip de un paquete del jugador ("file/<nombre>"), o null si es de Minecraft o de un mod. */
	public static Path location(String packId) {
		if (!packId.startsWith("file/")) return null;
		Path root = Minecraft.getInstance().getResourcePackDirectory();
		Path path = root.resolve(packId.substring("file/".length())).normalize();
		return path.startsWith(root) && Files.exists(path) ? path : null;
	}

	public static boolean isZip(Path pack) {
		return Files.isRegularFile(pack) && pack.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
	}

	/** Id de paquete de una carpeta o .zip de la carpeta resourcepacks. */
	public static String packId(Path pack) {
		return "file/" + pack.getFileName().toString();
	}

	/** Carpeta nueva junto a {@code base} con ese nombre o, si ya existe, con " (2)", " (3)"... */
	private static Path freeFolder(Path parent, String name) {
		String clean = name.replaceAll("[\\\\/:*?\"<>|]", "").trim();
		if (clean.isEmpty()) clean = "My Pack";
		Path path = parent.resolve(clean);
		for (int n = 2; Files.exists(path); n++) path = parent.resolve(clean + " (" + n + ")");
		return path;
	}

	/** Descomprime un paquete .zip en una carpeta a su lado (el .zip se queda como copia de seguridad). */
	public static Path unzip(Path zip) throws IOException {
		String name = zip.getFileName().toString();
		Path folder = freeFolder(zip.getParent(), name.substring(0, name.length() - 4));
		Files.createDirectories(folder);
		try (ZipInputStream input = new ZipInputStream(Files.newInputStream(zip))) {
			ZipEntry entry;
			while ((entry = input.getNextEntry()) != null) {
				Path target = folder.resolve(entry.getName()).normalize();
				// Nada fuera de la carpeta ("../" en el .zip).
				if (!target.startsWith(folder)) continue;
				if (entry.isDirectory()) {
					Files.createDirectories(target);
				} else {
					Files.createDirectories(target.getParent());
					Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
		// Algunos .zip llevan todo dentro de una carpeta: se sube un nivel para que pack.mcmeta quede en la raíz.
		if (!Files.exists(folder.resolve("pack.mcmeta"))) {
			try (var children = Files.list(folder)) {
				List<Path> list = children.toList();
				if (list.size() == 1 && Files.isDirectory(list.get(0)) && Files.exists(list.get(0).resolve("pack.mcmeta"))) {
					Path inner = list.get(0);
					try (var files = Files.list(inner)) {
						for (Path file : files.toList()) Files.move(file, folder.resolve(file.getFileName().toString()));
					}
					Files.delete(inner);
				}
			}
		}
		return folder;
	}

	/**
	 * Crea un paquete vacío en la carpeta resourcepacks, con el formato de esta versión de Minecraft (así sale como
	 * compatible). La resolución queda apuntada en la descripción y en un archivo para el editor.
	 */
	public static Path create(String name, int resolution) throws IOException {
		Path folder = freeFolder(Minecraft.getInstance().getResourcePackDirectory(), name);
		Files.createDirectories(folder.resolve("assets/minecraft/textures/item"));
		Files.createDirectories(folder.resolve("assets/minecraft/textures/block"));
		String format = packFormatJson();
		String meta = "{\n\t\"pack\": {\n\t\t\"description\": \"" + folder.getFileName().toString().replace("\"", "'")
				+ " - " + resolution + "x, made with FreedomClient\",\n" + format + "\n\t}\n}\n";
		Files.writeString(folder.resolve("pack.mcmeta"), meta, StandardCharsets.UTF_8);
		Files.writeString(folder.resolve(RESOLUTION_FILE), Integer.toString(resolution), StandardCharsets.UTF_8);
		return folder;
	}

	/** El editor apunta aquí la resolución de los paquetes que crea (en los demás se deduce de sus texturas). */
	private static final String RESOLUTION_FILE = "freedomclient-resolution.txt";

	/** Las líneas de formato del pack.mcmeta para esta versión de Minecraft (mayor.menor desde 1.21.9). */
	private static String packFormatJson() {
		int major = net.minecraft.SharedConstants.RESOURCE_PACK_FORMAT_MAJOR;
		int minor = net.minecraft.SharedConstants.RESOURCE_PACK_FORMAT_MINOR;
		return "\t\t\"pack_format\": " + major + ",\n\t\t\"min_format\": [" + major + ", " + minor + "],\n\t\t\"max_format\": ["
				+ major + ", " + minor + "]";
	}

	/** Archivo de una textura dentro del paquete (carpeta). */
	public static Path textureFile(Path pack, Identifier texture) {
		return pack.resolve("assets").resolve(texture.getNamespace()).resolve(texture.getPath());
	}

	/** Ancho y alto de un PNG leyendo solo su cabecera, o null si no se puede. */
	public static int[] pngSize(InputStream input) throws IOException {
		byte[] header = input.readNBytes(24);
		if (header.length < 24 || header[1] != 'P' || header[2] != 'N' || header[3] != 'G') return null;
		int width = ((header[16] & 0xFF) << 24) | ((header[17] & 0xFF) << 16) | ((header[18] & 0xFF) << 8) | (header[19] & 0xFF);
		int height = ((header[20] & 0xFF) << 24) | ((header[21] & 0xFF) << 16) | ((header[22] & 0xFF) << 8) | (header[23] & 0xFF);
		return new int[] {width, height};
	}

	/** Tamaño de la textura de Minecraft (sin paquetes), o null si no existe. */
	public static int[] vanillaSize(Identifier texture) {
		try {
			var supplier = Minecraft.getInstance().getVanillaPackResources().getResource(net.minecraft.server.packs.PackType.CLIENT_RESOURCES, texture);
			if (supplier == null) return null;
			try (InputStream input = supplier.get()) {
				return pngSize(input);
			}
		} catch (IOException e) {
			return null;
		}
	}

	/**
	 * Resolución del paquete en píxeles por bloque (16 = como Minecraft, 32, 64...): la apuntada al crearlo o, si no,
	 * la que más se repite comparando sus texturas de bloques y objetos con las de Minecraft. 16 si no tiene ninguna.
	 */
	public static int resolution(Path pack) {
		try {
			Path saved = pack.resolve(RESOLUTION_FILE);
			if (Files.exists(saved)) return clampResolution(Integer.parseInt(Files.readString(saved).trim()));
		} catch (IOException | NumberFormatException ignored) {
		}
		Map<Integer, Integer> votes = new HashMap<>();
		for (String folder : new String[] {"block", "item"}) {
			Path dir = pack.resolve("assets/minecraft/textures").resolve(folder);
			if (!Files.isDirectory(dir)) continue;
			try (var files = Files.list(dir)) {
				for (Path file : files.filter(p -> p.toString().endsWith(".png")).limit(40).toList()) {
					int[] vanilla = vanillaSize(Identifier.withDefaultNamespace("textures/" + folder + "/" + file.getFileName()));
					if (vanilla == null || vanilla[0] == 0) continue;
					int[] own;
					try (InputStream input = Files.newInputStream(file)) {
						own = pngSize(input);
					}
					if (own == null) continue;
					int res = Math.round(16.0F * own[0] / vanilla[0]);
					votes.merge(res, 1, Integer::sum);
				}
			} catch (IOException ignored) {
			}
		}
		return clampResolution(votes.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(16));
	}

	private static int clampResolution(int res) {
		for (int option : new int[] {16, 32, 64, 128, 256}) {
			if (res <= option) return option;
		}
		return 256;
	}

	/**
	 * Imagen de partida para editar una textura: la del paquete si ya la tiene o, si no, la que se ve ahora (de los
	 * paquetes de debajo o de Minecraft), escalada a la resolución del paquete sin suavizar.
	 */
	public static NativeImage load(Path pack, Identifier texture, int resolution) throws IOException {
		Path own = textureFile(pack, texture);
		if (Files.exists(own)) {
			try (InputStream input = Files.newInputStream(own)) {
				return NativeImage.read(input);
			}
		}
		NativeImage source = null;
		List<Resource> stack = Minecraft.getInstance().getResourceManager().getResourceStack(texture);
		String id = packId(pack);
		for (int i = stack.size() - 1; i >= 0 && source == null; i--) {
			Resource resource = stack.get(i);
			if (resource.sourcePackId().equals(id)) continue;
			try (InputStream input = resource.open()) {
				source = NativeImage.read(input);
			} catch (IOException ignored) {
			}
		}
		int[] vanilla = vanillaSize(texture);
		int baseWidth = vanilla != null ? vanilla[0] : source != null ? source.getWidth() : 16;
		int width = Math.max(1, baseWidth * resolution / 16);
		if (source == null) {
			int height = vanilla != null ? vanilla[1] * resolution / 16 : width;
			return new NativeImage(width, Math.max(1, height), true);
		}
		int height = Math.max(1, source.getHeight() * width / source.getWidth());
		if (source.getWidth() == width && source.getHeight() == height) return source;
		NativeImage scaled = new NativeImage(width, height, true);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				scaled.setPixel(x, y, source.getPixel(x * source.getWidth() / width, y * source.getHeight() / height));
			}
		}
		source.close();
		return scaled;
	}

	/**
	 * Guarda la textura en el paquete. Si la textura es animada (tiene .mcmeta) y el paquete no tiene el suyo, se copia
	 * el de debajo: Minecraft solo lee la animación del mismo paquete que la imagen.
	 */
	public static void save(Path pack, Identifier texture, NativeImage image) throws IOException {
		Path file = textureFile(pack, texture);
		Files.createDirectories(file.getParent());
		image.writeToFile(file);
		Path meta = file.resolveSibling(file.getFileName() + ".mcmeta");
		if (!Files.exists(meta)) {
			Identifier metaId = Identifier.fromNamespaceAndPath(texture.getNamespace(), texture.getPath() + ".mcmeta");
			List<Resource> stack = Minecraft.getInstance().getResourceManager().getResourceStack(metaId);
			if (!stack.isEmpty()) {
				try (InputStream input = stack.get(stack.size() - 1).open()) {
					Files.copy(input, meta);
				}
			}
		}
	}

	/** Texturas de objetos o de bloques que hay ahora (de Minecraft, de los mods y de los paquetes puestos). */
	public static List<Identifier> textures(String folder) {
		Map<Identifier, Resource> found = Minecraft.getInstance().getResourceManager()
				.listResources("textures/" + folder, id -> id.getPath().endsWith(".png"));
		List<Identifier> list = new ArrayList<>(found.keySet());
		list.sort((a, b) -> {
			boolean va = a.getNamespace().equals("minecraft");
			boolean vb = b.getNamespace().equals("minecraft");
			if (va != vb) return va ? -1 : 1;
			return a.getPath().compareTo(b.getPath());
		});
		return list;
	}

	/** Nombre para enseñar: "diamond_sword" → "Diamond sword" (y el mod delante si no es de Minecraft). */
	public static String displayName(Identifier texture) {
		String path = texture.getPath();
		String name = path.substring(path.lastIndexOf('/') + 1).replace(".png", "").replace('_', ' ');
		if (!name.isEmpty()) name = Character.toUpperCase(name.charAt(0)) + name.substring(1);
		return texture.getNamespace().equals("minecraft") ? name : name + " (" + texture.getNamespace() + ")";
	}

	/** Tamaño de una textura de las que hay ahora (para las miniaturas), o null. */
	public static Optional<int[]> currentSize(Identifier texture) {
		try {
			var resource = Minecraft.getInstance().getResourceManager().getResource(texture);
			if (resource.isEmpty()) return Optional.empty();
			try (InputStream input = resource.get().open()) {
				return Optional.ofNullable(pngSize(input));
			}
		} catch (IOException e) {
			return Optional.empty();
		}
	}

	// ------------------------------------------------------------------ Fusión: copiar de otro paquete al tuyo

	/**
	 * Resolución de un paquete abierto (de cualquier tipo: carpeta, .zip o el de Minecraft) comparando sus texturas de
	 * bloques y objetos con las de Minecraft. 16 si no se puede saber.
	 */
	public static int resolution(net.minecraft.server.packs.PackResources resources) {
		Map<Integer, Integer> votes = new HashMap<>();
		int[] seen = {0};
		for (String folder : new String[] {"block", "item"}) {
			resources.listResources(net.minecraft.server.packs.PackType.CLIENT_RESOURCES, "minecraft", "textures/" + folder, (id, supplier) -> {
				if (seen[0] >= 60 || !id.getPath().endsWith(".png")) return;
				seen[0]++;
				int[] vanilla = vanillaSize(id);
				if (vanilla == null || vanilla[0] == 0) return;
				try (InputStream input = supplier.get()) {
					int[] own = pngSize(input);
					if (own != null) votes.merge(Math.round(16.0F * own[0] / vanilla[0]), 1, Integer::sum);
				} catch (IOException ignored) {
				}
			});
		}
		return clampResolution(votes.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(16));
	}

	/**
	 * Copia un archivo de otro paquete al tuyo (y su .mcmeta si lo tiene). Las texturas se escalan sin suavizar de
	 * {@code fromRes} a {@code toRes} si se pide; los sonidos y lo demás se copian tal cual.
	 */
	public static void copy(net.minecraft.server.packs.PackResources from, Identifier id, Path pack, int fromRes, int toRes, boolean scale)
			throws IOException {
		var supplier = from.getResource(net.minecraft.server.packs.PackType.CLIENT_RESOURCES, id);
		if (supplier == null) throw new IOException("not found: " + id);
		Path file = textureFile(pack, id);
		Files.createDirectories(file.getParent());
		boolean image = id.getPath().endsWith(".png");
		if (image && scale && fromRes != toRes) {
			try (InputStream input = supplier.get(); NativeImage source = NativeImage.read(input)) {
				int width = Math.max(1, source.getWidth() * toRes / fromRes);
				int height = Math.max(1, source.getHeight() * toRes / fromRes);
				try (NativeImage scaled = new NativeImage(width, height, true)) {
					for (int y = 0; y < height; y++) {
						for (int x = 0; x < width; x++) {
							scaled.setPixel(x, y, source.getPixel(x * source.getWidth() / width, y * source.getHeight() / height));
						}
					}
					scaled.writeToFile(file);
				}
			}
		} else {
			try (InputStream input = supplier.get()) {
				Files.copy(input, file, StandardCopyOption.REPLACE_EXISTING);
			}
		}
		var meta = from.getResource(net.minecraft.server.packs.PackType.CLIENT_RESOURCES,
				Identifier.fromNamespaceAndPath(id.getNamespace(), id.getPath() + ".mcmeta"));
		Path metaFile = file.resolveSibling(file.getFileName() + ".mcmeta");
		if (meta != null) {
			try (InputStream input = meta.get()) {
				Files.copy(input, metaFile, StandardCopyOption.REPLACE_EXISTING);
			}
		} else if (image) {
			// Si la nueva no es animada, que no se quede la animación de la de antes.
			Files.deleteIfExists(metaFile);
		}
	}
}
