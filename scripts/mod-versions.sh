#!/usr/bin/env bash
# Lista las últimas versiones en Modrinth de los mods integrados para la versión de Minecraft del proyecto.
# Las mods que no existen en Modrinth o no tienen versión para esta versión de Minecraft aparecen vacías.
set -uo pipefail

MC_VERSION="${MC_VERSION:-$(grep '^minecraft_version=' gradle.properties | cut -d= -f2)}"
MODS="${MODS:-sodium lithium ferrite-core immediatelyfast continuity debugify yacl mouse-tweaks fast-ip-ping moreculling cloth-config c2me-fabric krypton sodium-extra}"

for mod in $MODS; do
	echo "== $mod (Minecraft $MC_VERSION)"
	curl -fsS "https://api.modrinth.com/v2/project/$mod" -H 'User-Agent: FreedomClient/mod-versions' 2>/dev/null |
		jq -r '"  project=\(.id)  license=\(.license.id)"' || true
	curl -fsS -G "https://api.modrinth.com/v2/project/$mod/version" \
		--data-urlencode "game_versions=[\"$MC_VERSION\"]" \
		--data-urlencode 'loaders=["fabric"]' \
		-H 'User-Agent: FreedomClient/mod-versions' 2>/dev/null |
		jq -r '.[:3][] | "  \(.version_number)  id=\(.id)  [\(.version_type), \(.date_published[:10])]  deps: \([.dependencies[] | select(.dependency_type == "required") | .project_id] | join(","))  incompatible: \([.dependencies[] | select(.dependency_type == "incompatible") | .project_id] | join(","))"' || echo "  (not found)"
done

# Fabric Loader, Fabric API y Loom para esa versión.
echo "== fabric meta (Minecraft $MC_VERSION)"
curl -fsS "https://meta.fabricmc.net/v2/versions/loader/$MC_VERSION" 2>/dev/null | jq -r '.[:3][] | "  loader \(.loader.version) stable=\(.loader.stable)"' || echo "  (no loader)"
curl -fsS "https://meta.fabricmc.net/v2/versions/game" 2>/dev/null | jq -r '[.[] | select(.version | startswith("26."))][:12][] | "  game \(.version) stable=\(.stable)"' || true
curl -fsS "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml" 2>/dev/null | grep -o "<version>[^<]*+$MC_VERSION</version>" | tail -3 || true
curl -fsS "https://maven.fabricmc.net/net/fabricmc/fabric-loom/maven-metadata.xml" 2>/dev/null | grep -o '<version>[^<]*</version>' | tail -8 || true
curl -fsS "https://maven.fabricmc.net/net/fabricmc/fabric-loom/net.fabricmc.fabric-loom.gradle.plugin/maven-metadata.xml" 2>/dev/null | grep -o '<version>[^<]*</version>' | tail -5 || echo "  (no fabric-loom plugin marker)"
curl -fsS "https://maven.fabricmc.net/net/fabricmc/intermediary/maven-metadata.xml" 2>/dev/null | grep -o '<version>26[^<]*</version>' | tail -5 || true

