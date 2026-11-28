use anyhow::{Context, Result, bail};
use serde::Serialize;
use std::path::{Path, PathBuf};

use crate::client::{is_client_jar, jar_name};

/// Un mod externo de la carpeta mods del perfil.
#[derive(Clone, Debug, Serialize)]
pub struct ModInfo {
    pub file: String,
    pub id: String,
    pub name: String,
    pub version: String,
    pub description: String,
    pub enabled: bool,
    pub size: u64,
}

const DISABLED: &str = ".disabled";

/// Carpeta de mods del perfil para esa versión de Minecraft. Las dos versiones comparten la carpeta del perfil (y con
/// ella las opciones y la configuración), pero no los mods: 1.21.11 usa "mods", como siempre, y las demás
/// "mods-<versión>" (se le dice a Fabric con -Dfabric.modsFolder).
pub fn mods_dir(game_dir: &Path, minecraft: &str) -> PathBuf {
    if minecraft == crate::MINECRAFT_VERSION {
        game_dir.join("mods")
    } else {
        game_dir.join(format!("mods-{minecraft}"))
    }
}

/// Mods que ha puesto el jugador (FreedomClient va aparte y lo gestiona el launcher).
pub fn list(game_dir: &Path, minecraft: &str) -> Vec<ModInfo> {
    let Ok(entries) = std::fs::read_dir(mods_dir(game_dir, minecraft)) else { return Vec::new() };
    let mut mods: Vec<ModInfo> = entries
        .flatten()
        .filter_map(|entry| {
            let file = entry.file_name().to_string_lossy().into_owned();
            let enabled = file.ends_with(".jar");
            if (!enabled && !file.ends_with(&format!(".jar{DISABLED}"))) || is_client_jar(&file) {
                return None;
            }
            let size = entry.metadata().map(|m| m.len()).unwrap_or(0);
            let meta = read_metadata(&entry.path());
            let fallback = file.trim_end_matches(DISABLED).trim_end_matches(".jar").to_string();
            Some(ModInfo {
                name: meta.as_ref().and_then(|m| m.1.clone()).unwrap_or_else(|| fallback.clone()),
                id: meta.as_ref().map(|m| m.0.clone()).unwrap_or(fallback),
                version: meta.as_ref().and_then(|m| m.2.clone()).unwrap_or_default(),
                description: meta.and_then(|m| m.3).unwrap_or_default(),
                file,
                enabled,
                size,
            })
        })
        .collect();
    mods.sort_by_key(|m| m.name.to_lowercase());
    mods
}

/// id, nombre, versión y descripción del fabric.mod.json que va dentro del .jar.
fn read_metadata(jar: &Path) -> Option<(String, Option<String>, Option<String>, Option<String>)> {
    let file = std::fs::File::open(jar).ok()?;
    let mut archive = zip::ZipArchive::new(file).ok()?;
    let entry = archive.by_name("fabric.mod.json").ok()?;
    let json: serde_json::Value = serde_json::from_reader(entry).ok()?;
    let text = |key: &str| json.get(key).and_then(|v| v.as_str()).map(str::to_string);
    Some((text("id")?, text("name"), text("version"), text("description")))
}

/// Copia mods al perfil. Devuelve cuántos se han añadido.
pub fn add(game_dir: &Path, minecraft: &str, files: &[PathBuf]) -> Result<usize> {
    let dir = mods_dir(game_dir, minecraft);
    std::fs::create_dir_all(&dir)?;
    let mut added = 0;
    for file in files {
        let name = file.file_name().context("invalid file")?.to_string_lossy().into_owned();
        if !name.to_lowercase().ends_with(".jar") {
            continue;
        }
        if is_client_jar(&name) {
            continue;
        }
        std::fs::copy(file, dir.join(&name)).with_context(|| format!("copying {name}"))?;
        let _ = std::fs::remove_file(dir.join(format!("{name}{DISABLED}")));
        added += 1;
    }
    Ok(added)
}

fn checked(game_dir: &Path, minecraft: &str, file: &str) -> Result<PathBuf> {
    if file.contains(['/', '\\']) || file.contains("..") || is_client_jar(file) {
        bail!("invalid mod file");
    }
    Ok(mods_dir(game_dir, minecraft).join(file))
}

/// Activa o desactiva un mod renombrándolo a .jar.disabled (Fabric no carga esos).
pub fn set_enabled(game_dir: &Path, minecraft: &str, file: &str, enabled: bool) -> Result<()> {
    let path = checked(game_dir, minecraft, file)?;
    let base = file.trim_end_matches(DISABLED);
    let target = if enabled { base.to_string() } else { format!("{base}{DISABLED}") };
    if target != file {
        std::fs::rename(path, mods_dir(game_dir, minecraft).join(target))?;
    }
    Ok(())
}

pub fn remove(game_dir: &Path, minecraft: &str, file: &str) -> Result<()> {
    Ok(std::fs::remove_file(checked(game_dir, minecraft, file)?)?)
}

/// Pone el .jar de FreedomClient de esa versión en su carpeta de mods (copia solo si ha cambiado) y quita los de otras
/// versiones que hubiera en ella.
pub fn install_client(game_dir: &Path, minecraft: &str, cached_jar: &Path) -> Result<()> {
    let dir = mods_dir(game_dir, minecraft);
    std::fs::create_dir_all(&dir)?;
    let name = jar_name(minecraft);
    if let Ok(entries) = std::fs::read_dir(&dir) {
        for entry in entries.flatten() {
            let file = entry.file_name().to_string_lossy().into_owned();
            if is_client_jar(&file) && file != name {
                let _ = std::fs::remove_file(entry.path());
            }
        }
    }
    let target = dir.join(&name);
    let same = match (std::fs::metadata(&target), std::fs::metadata(cached_jar)) {
        (Ok(a), Ok(b)) => a.len() == b.len() && crate::http::sha1_file(&target).ok() == crate::http::sha1_file(cached_jar).ok(),
        _ => false,
    };
    if !same {
        std::fs::copy(cached_jar, &target)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use std::path::Path;

    #[test]
    fn mods_folder_per_version() {
        let game = Path::new("/games/fc");
        assert_eq!(super::mods_dir(game, "1.21.11"), game.join("mods"));
        assert_eq!(super::mods_dir(game, "26.2"), game.join("mods-26.2"));
        assert!(crate::client::is_client_jar("FreedomClient-26.2.jar"));
        assert!(crate::client::is_client_jar("FreedomClient-1.21.11.jar.disabled"));
        assert!(!crate::client::is_client_jar("sodium-0.8.jar"));
    }

    #[test]
    fn install_client_replaces_other_versions() {
        let dir = std::env::temp_dir().join(format!("fc-mods-test-{}", std::process::id()));
        let game = dir.join("game");
        let cached = dir.join("FreedomClient-26.2.jar");
        std::fs::create_dir_all(game.join("mods-26.2")).unwrap();
        std::fs::write(game.join("mods-26.2").join("FreedomClient-1.21.11.jar"), b"old").unwrap();
        std::fs::write(&cached, b"new").unwrap();
        super::install_client(&game, "26.2", &cached).unwrap();
        assert!(game.join("mods-26.2").join("FreedomClient-26.2.jar").is_file());
        assert!(!game.join("mods-26.2").join("FreedomClient-1.21.11.jar").exists());
        let _ = std::fs::remove_dir_all(dir);
    }
}
