// En Windows no se abre una consola junto al launcher.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use fc_core::discord::{Activity, Presence};
use fc_core::launch::{LaunchOptions, build_command, log_file, spawn};
use fc_core::paths::Paths;
use fc_core::settings::{self, Account, Accounts, AfterLaunch, LaunchWith, Profile, Settings, now};
use fc_core::leftovers::{self, Leftovers};
use fc_core::{auth, client, mods, official, selfupdate, transfer};
use serde::Serialize;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tauri::{AppHandle, Emitter, Manager, State};
use tauri_plugin_opener::OpenerExt;

struct AppState {
    paths: Paths,
    http: fc_core::reqwest::Client,
    settings: Mutex<Settings>,
    profiles: Mutex<Vec<Profile>>,
    accounts: Mutex<Accounts>,
    presence: Mutex<Option<Presence>>,
    /// Perfil que se está jugando (o preparando) ahora mismo.
    running: Mutex<Option<String>>,
    started: u64,
}

type CmdResult<T> = Result<T, String>;

fn err(e: impl std::fmt::Display) -> String {
    e.to_string()
}

#[derive(Serialize)]
struct AccountView {
    uuid: String,
    name: String,
    kind: &'static str,
}

impl From<&Account> for AccountView {
    fn from(account: &Account) -> Self {
        Self {
            uuid: account.uuid().to_string(),
            name: account.name().to_string(),
            kind: match account {
                Account::Microsoft { .. } => "microsoft",
                Account::Offline { .. } => "offline",
            },
        }
    }
}

#[derive(Serialize)]
struct StateView {
    settings: Settings,
    profiles: Vec<Profile>,
    accounts: Vec<AccountView>,
    owns_game: bool,
    total_memory_mb: u64,
    auto_memory_mb: u32,
    /// Commit del FreedomClient instalado para cada versión de Minecraft.
    client_commits: std::collections::HashMap<&'static str, Option<String>>,
    launcher_version: &'static str,
    /// Commit con el que se compiló esta versión del launcher (vacío en compilaciones locales).
    launcher_commit: &'static str,
    /// Solo para las capturas de CI: deja la pantalla de carga a la vista.
    splash_hold: bool,
    /// Versión de los perfiles que no dicen otra.
    minecraft_version: &'static str,
    /// Versiones de Minecraft que se pueden elegir en un perfil.
    minecraft_versions: &'static [&'static str],
    running: Option<String>,
    data_dir: String,
}

#[derive(Clone, Serialize)]
struct ProgressEvent {
    stage: String,
    done: u64,
    total: u64,
}

impl AppState {
    fn save_settings(&self) -> CmdResult<()> {
        settings::save(&settings::settings_path(&self.paths), &*self.settings.lock().unwrap()).map_err(err)
    }
    fn save_profiles(&self) -> CmdResult<()> {
        settings::save(&settings::profiles_path(&self.paths), &*self.profiles.lock().unwrap()).map_err(err)
    }
    fn save_accounts(&self) -> CmdResult<()> {
        settings::save(&settings::accounts_path(&self.paths), &*self.accounts.lock().unwrap()).map_err(err)
    }
    fn profile(&self, id: &str) -> CmdResult<Profile> {
        self.profiles.lock().unwrap().iter().find(|p| p.id == id).cloned().ok_or_else(|| "Profile not found".to_string())
    }
    /// Carpeta del perfil y su versión de Minecraft (los mods van en la carpeta de esa versión).
    fn game_dir_and_version(&self, id: &str) -> CmdResult<(PathBuf, &'static str)> {
        self.profile(id).map(|p| (self.paths.instance(&p.id), fc_core::minecraft_version(&p)))
    }

    /// Estado de Discord: se reinicia si cambia el ID o se desactiva.
    fn restart_presence(&self) {
        let settings = self.settings.lock().unwrap().clone();
        let mut presence = self.presence.lock().unwrap();
        *presence = if settings.discord_rpc { Presence::start(settings.discord_app_id.clone()) } else { None };
        drop(presence);
        self.set_presence("In the launcher", "");
    }

    fn set_presence(&self, details: &str, state: &str) {
        if let Some(presence) = self.presence.lock().unwrap().as_ref() {
            presence.set(Some(Activity { details: details.into(), state: state.into(), start: self.started }));
        }
    }
}

#[tauri::command]
fn load_state(state: State<'_, AppState>) -> StateView {
    let total = fc_core::system::total_memory_mb();
    let accounts = state.accounts.lock().unwrap();
    StateView {
        settings: state.settings.lock().unwrap().clone(),
        profiles: state.profiles.lock().unwrap().clone(),
        accounts: accounts.accounts.iter().map(AccountView::from).collect(),
        owns_game: accounts.owns_game,
        total_memory_mb: total,
        auto_memory_mb: settings::auto_memory_mb(total),
        client_commits: fc_core::MINECRAFT_VERSIONS.iter().map(|v| (*v, client::installed_commit(&state.paths, v))).collect(),
        launcher_version: env!("CARGO_PKG_VERSION"),
        launcher_commit: BUILD_COMMIT,
        splash_hold: std::env::var_os("FC_SPLASH_HOLD").is_some(),
        minecraft_version: fc_core::MINECRAFT_VERSION,
        minecraft_versions: fc_core::MINECRAFT_VERSIONS,
        running: state.running.lock().unwrap().clone(),
        data_dir: state.paths.root.to_string_lossy().into_owned(),
    }
}

/// Busca el launcher oficial en todos los discos (para el botón "Detect" de Configuración).
#[tauri::command]
async fn detect_official_launcher() -> Option<String> {
    tauri::async_runtime::spawn_blocking(|| official::find_launcher().map(|p| p.to_string_lossy().into_owned()))
        .await
        .ok()
        .flatten()
}

#[tauri::command]
fn save_settings(state: State<'_, AppState>, settings: Settings) -> CmdResult<()> {
    let restart = {
        let mut current = state.settings.lock().unwrap();
        let restart = current.discord_rpc != settings.discord_rpc || current.discord_app_id != settings.discord_app_id;
        *current = settings;
        restart
    };
    state.save_settings()?;
    if restart {
        state.restart_presence();
    }
    Ok(())
}

#[tauri::command]
fn select_profile(state: State<'_, AppState>, id: String) -> CmdResult<()> {
    state.settings.lock().unwrap().selected_profile = id;
    state.save_settings()
}

#[tauri::command]
fn save_profile(state: State<'_, AppState>, mut profile: Profile) -> CmdResult<Profile> {
    profile.name = profile.name.trim().chars().take(32).collect();
    profile.minecraft_version = fc_core::minecraft_version(&profile).to_string();
    if profile.name.is_empty() {
        return Err("The profile needs a name".into());
    }
    {
        let mut profiles = state.profiles.lock().unwrap();
        if profile.id.is_empty() {
            profile.id = settings::new_profile_id();
            profile.created = now();
            profiles.push(profile.clone());
        } else if let Some(existing) = profiles.iter_mut().find(|p| p.id == profile.id) {
            profile.created = existing.created;
            profile.last_played = existing.last_played;
            *existing = profile.clone();
        } else {
            return Err("Profile not found".into());
        }
    }
    let version = fc_core::minecraft_version(&profile);
    std::fs::create_dir_all(mods::mods_dir(&state.paths.instance(&profile.id), version)).map_err(err)?;
    state.save_profiles()?;
    Ok(profile)
}

#[tauri::command]
fn delete_profile(state: State<'_, AppState>, id: String, delete_files: bool) -> CmdResult<()> {
    if state.running.lock().unwrap().as_deref() == Some(id.as_str()) {
        return Err("This profile is running".into());
    }
    {
        let mut profiles = state.profiles.lock().unwrap();
        if profiles.len() <= 1 {
            return Err("You need at least one profile".into());
        }
        profiles.retain(|p| p.id != id);
    }
    state.save_profiles()?;
    if delete_files {
        let dir = state.paths.instance(&id);
        if dir.starts_with(state.paths.instances()) && dir != state.paths.instances() {
            let _ = std::fs::remove_dir_all(dir);
        }
    }
    Ok(())
}

#[tauri::command]
fn list_mods(state: State<'_, AppState>, id: String) -> CmdResult<Vec<mods::ModInfo>> {
    let (dir, version) = state.game_dir_and_version(&id)?;
    Ok(mods::list(&dir, version))
}

#[tauri::command]
fn add_mods(state: State<'_, AppState>, id: String, files: Vec<String>) -> CmdResult<usize> {
    let files: Vec<PathBuf> = files.into_iter().map(PathBuf::from).collect();
    let (dir, version) = state.game_dir_and_version(&id)?;
    mods::add(&dir, version, &files).map_err(|e| format!("{e:#}"))
}

#[tauri::command]
fn toggle_mod(state: State<'_, AppState>, id: String, file: String, enabled: bool) -> CmdResult<()> {
    let (dir, version) = state.game_dir_and_version(&id)?;
    mods::set_enabled(&dir, version, &file, enabled).map_err(err)
}

#[tauri::command]
fn remove_mod(state: State<'_, AppState>, id: String, file: String) -> CmdResult<()> {
    let (dir, version) = state.game_dir_and_version(&id)?;
    mods::remove(&dir, version, &file).map_err(err)
}

/// Abre carpetas o el log con la aplicación del sistema.
#[tauri::command]
fn open_path(app: AppHandle, state: State<'_, AppState>, id: String, target: String) -> CmdResult<()> {
    let path = match target.as_str() {
        "launcher" => state.paths.root.clone(),
        other => {
            let (dir, version) = state.game_dir_and_version(&id)?;
            match other {
                "mods" => mods::mods_dir(&dir, version),
                "screenshots" => dir.join("screenshots"),
                "resourcepacks" => dir.join("resourcepacks"),
                "log" => {
                    let log = log_file(&dir);
                    if !log.exists() {
                        return Err("There is no log yet: launch the game first".into());
                    }
                    log
                }
                _ => dir,
            }
        }
    };
    if !path.exists() {
        std::fs::create_dir_all(&path).map_err(err)?;
    }
    app.opener().open_path(path.to_string_lossy(), None::<&str>).map_err(err)
}

#[tauri::command]
async fn export_profile(state: State<'_, AppState>, id: String, path: String, options: transfer::ExportOptions) -> CmdResult<transfer::Summary> {
    let profile = state.profile(&id)?;
    let mut target = PathBuf::from(path);
    if target.extension().map(|e| e != transfer::EXTENSION).unwrap_or(true) {
        target.set_extension(transfer::EXTENSION);
    }
    let paths = state.paths.clone();
    tauri::async_runtime::spawn_blocking(move || transfer::export(&paths, &profile, &target, options))
        .await
        .map_err(err)?
        .map_err(|e| format!("{e:#}"))
}

#[tauri::command]
fn export_sizes(state: State<'_, AppState>, id: String) -> CmdResult<transfer::Sizes> {
    Ok(transfer::sizes(&state.paths, &state.profile(&id)?))
}

#[tauri::command]
async fn import_profile(state: State<'_, AppState>, path: String) -> CmdResult<Profile> {
    let names: Vec<String> = state.profiles.lock().unwrap().iter().map(|p| p.name.clone()).collect();
    let paths = state.paths.clone();
    let profile = tauri::async_runtime::spawn_blocking(move || transfer::import(&paths, std::path::Path::new(&path), &names))
        .await
        .map_err(err)?
        .map_err(|e| format!("{e:#}"))?;
    state.profiles.lock().unwrap().push(profile.clone());
    state.save_profiles()?;
    state.settings.lock().unwrap().selected_profile = profile.id.clone();
    state.save_settings()?;
    Ok(profile)
}

#[tauri::command]
fn open_url(app: AppHandle, url: String) -> CmdResult<()> {
    if !url.starts_with("https://") {
        return Err("Invalid link".into());
    }
    app.opener().open_url(url, None::<&str>).map_err(err)
}

#[tauri::command]
async fn login_start(state: State<'_, AppState>) -> CmdResult<auth::DeviceCode> {
    let client_id = state.settings.lock().unwrap().microsoft_client_id.clone();
    auth::start_device_code(&state.http, &client_id).await.map_err(|e| format!("{e:#}"))
}

#[tauri::command]
async fn login_poll(state: State<'_, AppState>, device_code: String) -> CmdResult<Option<AccountView>> {
    let client_id = state.settings.lock().unwrap().microsoft_client_id.clone();
    let Some(account) = auth::poll_device_code(&state.http, &client_id, &device_code).await.map_err(|e| format!("{e:#}"))? else {
        return Ok(None);
    };
    let view = AccountView::from(&account);
    {
        let mut accounts = state.accounts.lock().unwrap();
        accounts.accounts.retain(|a| a.uuid() != account.uuid());
        accounts.accounts.push(account);
        accounts.owns_game = true;
    }
    state.settings.lock().unwrap().selected_account = view.uuid.clone();
    state.save_accounts()?;
    state.save_settings()?;
    Ok(Some(view))
}

#[tauri::command]
fn add_offline(state: State<'_, AppState>, name: String) -> CmdResult<AccountView> {
    let name = name.trim().to_string();
    if !state.accounts.lock().unwrap().owns_game {
        return Err("Log in with a Microsoft account that owns Minecraft first".into());
    }
    if !(3..=16).contains(&name.len()) || !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
        return Err("Names use 3-16 letters, numbers or _".into());
    }
    let account = Account::offline(&name);
    let view = AccountView::from(&account);
    {
        let mut accounts = state.accounts.lock().unwrap();
        accounts.accounts.retain(|a| a.uuid() != account.uuid());
        accounts.accounts.push(account);
    }
    state.settings.lock().unwrap().selected_account = view.uuid.clone();
    state.save_accounts()?;
    state.save_settings()?;
    Ok(view)
}

#[tauri::command]
fn remove_account(state: State<'_, AppState>, uuid: String) -> CmdResult<()> {
    state.accounts.lock().unwrap().accounts.retain(|a| a.uuid() != uuid);
    state.save_accounts()
}

#[tauri::command]
fn select_account(state: State<'_, AppState>, uuid: String) -> CmdResult<()> {
    state.settings.lock().unwrap().selected_account = uuid;
    state.save_settings()
}

#[tauri::command]
async fn launch(app: AppHandle, state: State<'_, AppState>, id: String) -> CmdResult<()> {
    {
        let mut running = state.running.lock().unwrap();
        if running.is_some() {
            return Err("The game is already running".into());
        }
        *running = Some(id.clone());
    }
    let result = launch_inner(&app, &state, &id).await;
    if result.is_err() {
        *state.running.lock().unwrap() = None;
        state.set_presence("In the launcher", "");
    }
    result
}

/// Commit de GitHub con el que se compiló (lo pone build.rs); sirve para saber si hay una versión nueva.
const BUILD_COMMIT: &str = env!("FC_BUILD_COMMIT");

#[derive(Serialize)]
struct UpdateView {
    /// "disabled", "latest", "offline", "failed" o "restarting".
    status: &'static str,
    message: String,
}

impl UpdateView {
    fn new(status: &'static str, message: impl std::fmt::Display) -> Self {
        Self { status, message: message.to_string() }
    }
}

/// Se llama desde la pantalla de carga al abrir el launcher: si hay una versión nueva la descarga,
/// la pone en el sitio de esta y abre la nueva. Nunca impide usar el launcher si algo sale mal.
#[tauri::command]
async fn launcher_update(app: AppHandle, state: State<'_, AppState>) -> CmdResult<UpdateView> {
    let view = check_for_update(&app, &state).await?;
    let current = &BUILD_COMMIT[..7.min(BUILD_COMMIT.len())];
    let exe = std::env::current_exe().map(|p| p.display().to_string()).unwrap_or_default();
    selfupdate::log(&state.paths.root, &format!("{current} at {exe}: {} {}", view.status, view.message));
    Ok(view)
}

async fn check_for_update(app: &AppHandle, state: &AppState) -> CmdResult<UpdateView> {
    let exe = std::env::current_exe().map_err(err)?;
    selfupdate::cleanup(&exe);
    if !cfg!(windows) || BUILD_COMMIT.is_empty() || std::env::var_os("FC_NO_SELF_UPDATE").is_some() {
        return Ok(UpdateView::new("disabled", "Self-update only works in the published Windows builds"));
    }
    let release = match selfupdate::latest(&state.http).await {
        Ok(release) => release,
        Err(e) => return Ok(UpdateView::new("offline", format!("{e:#}"))),
    };
    // Para la prueba de Windows en GitHub: hace como si esta fuera una versión vieja, para que se actualice de verdad
    // (la que se abre después de actualizarse, con --after-update, ya no).
    let pretend_old = std::env::var_os("FC_PRETEND_OLD").is_some() && !std::env::args().any(|a| a == AFTER_UPDATE_ARG);
    if !selfupdate::is_newer(if pretend_old { "0000000" } else { BUILD_COMMIT }, &release) {
        return Ok(UpdateView::new("latest", &BUILD_COMMIT[..7.min(BUILD_COMMIT.len())]));
    }
    let progress = progress_emitter(app);
    let new = match selfupdate::download(&state.http, &release, &exe, &progress).await {
        Ok(new) => new,
        Err(e) => return Ok(UpdateView::new("failed", format!("{e:#}"))),
    };
    let swap = {
        let (new, exe) = (new.clone(), exe.clone());
        tauri::async_runtime::spawn_blocking(move || selfupdate::apply(&new, &exe)).await.map_err(err)?
    };
    if let Err(e) = swap {
        // No se dejó cambiar ahora (casi siempre el antivirus mirando el .exe nuevo): se cambia al cerrarse este.
        #[cfg(windows)]
        if selfupdate::swap_after_exit(&new, &exe, std::process::id()).is_ok() {
            let handle = app.clone();
            tauri::async_runtime::spawn(async move {
                tokio::time::sleep(std::time::Duration::from_millis(400)).await;
                handle.exit(0);
            });
            return Ok(UpdateView::new("restarting", format!("{} (after closing: {e:#})", &release.commit[..7.min(release.commit.len())])));
        }
        let _ = std::fs::remove_file(&new);
        return Ok(UpdateView::new("failed", format!("{e:#}")));
    }
    // La versión nueva espera un momento a que esta se cierre (y suelte WebView2) antes de abrir su ventana.
    if let Err(e) = std::process::Command::new(&exe).arg(AFTER_UPDATE_ARG).spawn() {
        return Ok(UpdateView::new("failed", format!("updated, but could not reopen the launcher: {e}")));
    }
    let handle = app.clone();
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(std::time::Duration::from_millis(400)).await;
        handle.exit(0);
    });
    Ok(UpdateView::new("restarting", &release.commit[..7.min(release.commit.len())]))
}

const AFTER_UPDATE_ARG: &str = "--after-update";

fn progress_emitter(app: &AppHandle) -> fc_core::Progress {
    let emitter = app.clone();
    Arc::new(move |stage: &str, done: u64, total: u64| {
        let _ = emitter.emit("progress", ProgressEvent { stage: stage.to_string(), done, total });
    })
}

/// Cierra o minimiza el launcher según Configuración. Devuelve true si se va a cerrar.
fn after_launch(app: &AppHandle, settings: &Settings) -> bool {
    match settings.after_launch {
        AfterLaunch::Close => {
            // El juego sigue solo; el launcher se cierra para no gastar memoria mientras juegas.
            let app = app.clone();
            tauri::async_runtime::spawn(async move {
                tokio::time::sleep(std::time::Duration::from_millis(1500)).await;
                app.exit(0);
            });
            true
        }
        AfterLaunch::Minimize => {
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.minimize();
            }
            false
        }
        AfterLaunch::KeepOpen => false,
    }
}

/// Antes de jugar: si un juego de FreedomClient (de cualquier perfil) o su Syncthing se quedó abierto en segundo plano
/// sin ventana (no terminó de cerrarse), se cierra, porque si no el launcher oficial dice que el juego sigue en marcha y
/// no deja jugar. Si hay uno abierto de verdad, con su ventana, no se abre otro.
async fn close_leftovers(app: &AppHandle, state: &AppState) -> CmdResult<()> {
    let game_dir = state.paths.instances();
    let found = tauri::async_runtime::spawn_blocking(move || leftovers::close_hidden(&game_dir)).await.unwrap_or(Leftovers::None);
    match found {
        Leftovers::StillOpen => Err("Minecraft is already open. Close it before playing again.".into()),
        Leftovers::Closed(names) => {
            // Se dice qué era, para saber si fue el juego o el Syncthing de FreedomPlayer del cliente.
            let mut kinds = names.clone();
            kinds.sort();
            kinds.dedup();
            let message = format!("Closed what was left open from the last game: {}", kinds.join(", "));
            eprintln!("{message} ({} process(es))", names.len());
            let _ = app.emit("notice", message);
            // Un momento para que el launcher oficial vea que ya no está.
            tokio::time::sleep(std::time::Duration::from_millis(800)).await;
            Ok(())
        }
        Leftovers::None => Ok(()),
    }
}

/// Launch con el launcher oficial: lo deja todo listo, abre el launcher oficial con el perfil elegido
/// y el juego arranca con su login al darle a Jugar.
async fn launch_official(app: &AppHandle, state: &AppState, settings: &Settings, profile: &Profile) -> CmdResult<()> {
    let progress = progress_emitter(app);
    official::install(&state.http, &state.paths, settings, profile, &progress).await.map_err(|e| format!("{e:#}"))?;
    progress("Opening the Minecraft Launcher", 0, 0);
    if !official::open_launcher(&settings.official_launcher_path) {
        return Err("FreedomClient is ready in the official Minecraft Launcher, but the launcher was not found on any drive. \
            Go to Settings → Minecraft Launcher location and click Browse to pick it, \
            or choose \"FreedomClient\" in Settings → Launch with."
            .into());
    }
    if let Some(p) = state.profiles.lock().unwrap().iter_mut().find(|p| p.id == profile.id) {
        p.last_played = now();
    }
    let _ = state.save_profiles();
    // El launcher oficial se encarga del juego: aquí no hay proceso que vigilar.
    *state.running.lock().unwrap() = None;
    let _ = app.emit("launched-official", profile.id.clone());
    after_launch(app, settings);
    Ok(())
}

async fn launch_inner(app: &AppHandle, state: &AppState, id: &str) -> CmdResult<()> {
    let settings = state.settings.lock().unwrap().clone();
    let profile = state.profile(id)?;
    close_leftovers(app, state).await?;
    if settings.launch_with == LaunchWith::Official {
        return launch_official(app, state, &settings, &profile).await;
    }
    let account = {
        let accounts = state.accounts.lock().unwrap();
        accounts
            .accounts
            .iter()
            .find(|a| a.uuid() == settings.selected_account)
            .or_else(|| accounts.accounts.first())
            .cloned()
            .ok_or_else(|| "Add an account first".to_string())?
    };
    state.set_presence("Launching the game", &profile.name);

    let progress = progress_emitter(app);
    let account = match &account {
        Account::Microsoft { .. } => {
            progress("Logging in", 0, 0);
            match auth::refresh_if_needed(&state.http, &settings.microsoft_client_id, &account).await {
                Ok(Some(fresh)) => {
                    let mut accounts = state.accounts.lock().unwrap();
                    if let Some(slot) = accounts.accounts.iter_mut().find(|a| a.uuid() == fresh.uuid()) {
                        *slot = fresh.clone();
                    }
                    drop(accounts);
                    state.save_accounts()?;
                    fresh
                }
                Ok(None) => account,
                Err(e) => return Err(format!("{e:#}")),
            }
        }
        Account::Offline { .. } => account,
    };

    let prepared = fc_core::prepare(&state.http, &state.paths, &settings, &profile, &progress).await.map_err(|e| format!("{e:#}"))?;
    progress("Starting Minecraft", 0, 0);
    let extra = format!("{} {}", settings.extra_jvm_args, profile.extra_jvm_args);
    let options = LaunchOptions {
        account,
        memory_mb: fc_core::memory_for(&settings, &profile),
        gc: settings.gc,
        extra_jvm_args: extra,
        width: settings.width,
        height: settings.height,
        fullscreen: settings.fullscreen,
        server: profile.server.clone(),
        discord_app_id: if settings.discord_rpc { settings.discord_app_id.clone() } else { String::new() },
    };
    let command = build_command(&state.paths, &prepared, &options);
    let mut child = spawn(command, &prepared.game_dir).map_err(|e| format!("{e:#}"))?;

    if let Some(p) = state.profiles.lock().unwrap().iter_mut().find(|p| p.id == profile.id) {
        p.last_played = now();
    }
    let _ = state.save_profiles();
    state.set_presence(&format!("Playing Minecraft {}", prepared.minecraft_version), &profile.name);
    let _ = app.emit("launched", profile.id.clone());

    if after_launch(app, &settings) {
        return Ok(());
    }

    let app = app.clone();
    std::thread::spawn(move || {
        let code = child.wait().ok().and_then(|s| s.code());
        let state = app.state::<AppState>();
        *state.running.lock().unwrap() = None;
        state.set_presence("In the launcher", "");
        if let Some(window) = app.get_webview_window("main") {
            let _ = window.unminimize();
            let _ = window.set_focus();
        }
        let _ = app.emit("game-exit", code);
    });
    Ok(())
}

fn main() {
    if std::env::args().any(|a| a == AFTER_UPDATE_ARG) {
        std::thread::sleep(std::time::Duration::from_millis(1500));
    }
    let paths = Paths::new(Paths::default_root());
    let _ = std::fs::create_dir_all(&paths.root);
    let mut settings: Settings = settings::load(&settings::settings_path(&paths));
    let profiles = settings::load_profiles(&paths);
    if !profiles.iter().any(|p| p.id == settings.selected_profile) {
        settings.selected_profile = profiles[0].id.clone();
    }
    let accounts: Accounts = settings::load(&settings::accounts_path(&paths));
    let _ = settings::save(&settings::settings_path(&paths), &settings);
    let state = AppState {
        http: fc_core::http::client(),
        settings: Mutex::new(settings),
        profiles: Mutex::new(profiles),
        accounts: Mutex::new(accounts),
        presence: Mutex::new(None),
        running: Mutex::new(None),
        started: now(),
        paths,
    };

    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_opener::init())
        .manage(state)
        .setup(|app| {
            app.state::<AppState>().restart_presence();
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            load_state,
            save_settings,
            select_profile,
            save_profile,
            delete_profile,
            list_mods,
            add_mods,
            toggle_mod,
            remove_mod,
            open_path,
            open_url,
            export_profile,
            export_sizes,
            import_profile,
            login_start,
            login_poll,
            add_offline,
            remove_account,
            select_account,
            launch,
            launcher_update,
            detect_official_launcher
        ])
        .run(tauri::generate_context!())
        .expect("error while running the launcher");
}
