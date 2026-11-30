//! Juegos de un perfil que se quedaron abiertos en segundo plano, sin ventana (no terminaron de cerrarse). El
//! launcher oficial de Minecraft cree entonces que el juego sigue en marcha y no deja jugar ("This game is already
//! running", error 0x800705b4), y el nuestro tampoco debería abrir otro encima. Antes de jugar se cierran.

use std::path::Path;

/// Lo que había del perfil antes de jugar.
#[derive(Debug, PartialEq, Eq)]
pub enum Leftovers {
    /// Nada abierto.
    None,
    /// Se cerraron tantos juegos que se habían quedado sin ventana.
    Closed(usize),
    /// El juego está abierto de verdad (con su ventana): no se toca.
    StillOpen,
}

/// Cierra los procesos de Java del juego de ese perfil (los que tienen su carpeta como --gameDir) que llevan más
/// de un minuto abiertos sin ventana. Si alguno tiene ventana, el juego está abierto y no se cierra nada.
pub fn close_hidden(game_dir: &Path) -> Leftovers {
    #[cfg(windows)]
    {
        windows::close_hidden(game_dir)
    }
    #[cfg(not(windows))]
    {
        let _ = game_dir;
        Leftovers::None
    }
}

/// Una línea de la lista de procesos: id, ventana (0 si no tiene), segundos abierto y línea de comandos.
#[derive(Debug, PartialEq, Eq)]
struct Process {
    pid: u32,
    window: bool,
    seconds: u64,
    command: String,
}

fn parse(line: &str) -> Option<Process> {
    let mut parts = line.trim_end_matches(['\r', '\n']).splitn(4, '\t');
    let pid = parts.next()?.trim().parse().ok()?;
    let window = parts.next()?.trim() != "0";
    let seconds = parts.next()?.trim().parse().unwrap_or(0);
    let command = parts.next().unwrap_or("").to_string();
    Some(Process { pid, window, seconds, command })
}

/// Si la línea de comandos es la de un juego que usa esa carpeta (sin distinguir mayúsculas ni el tipo de barra).
fn uses_dir(command: &str, game_dir: &Path) -> bool {
    let norm = |s: &str| s.replace('/', "\\").to_lowercase();
    let dir = norm(&game_dir.to_string_lossy());
    let dir = dir.trim_end_matches('\\');
    !dir.is_empty() && norm(command).contains(dir)
}

/// Qué hacer con los procesos: los que hay que cerrar, o None si el juego está abierto con su ventana.
fn decide(processes: &[Process], game_dir: &Path) -> Option<Vec<u32>> {
    let ours: Vec<&Process> = processes.iter().filter(|p| uses_dir(&p.command, game_dir)).collect();
    if ours.iter().any(|p| p.window) {
        return None;
    }
    // Uno que acaba de empezar todavía no tiene ventana: solo se cierran los que llevan más de un minuto.
    Some(ours.iter().filter(|p| p.seconds >= 60).map(|p| p.pid).collect())
}

#[cfg(windows)]
mod windows {
    use super::{Leftovers, decide, parse};
    use base64::Engine;
    use std::os::windows::process::CommandExt;
    use std::path::Path;
    use std::process::Command;

    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    /// Los procesos de Java con su ventana principal, los segundos que llevan abiertos y su línea de comandos.
    const LIST: &str = "$now = Get-Date; Get-CimInstance Win32_Process -Filter \"Name='javaw.exe' or Name='java.exe'\" | \
        ForEach-Object { $p = Get-Process -Id $_.ProcessId -ErrorAction SilentlyContinue; \
        $w = if ($p) { [int64]$p.MainWindowHandle } else { 0 }; \
        $s = [int64]($now - $_.CreationDate).TotalSeconds; \
        \"$($_.ProcessId)`t$w`t$s`t$($_.CommandLine)\" }";

    pub fn close_hidden(game_dir: &Path) -> Leftovers {
        // El script va codificado (UTF-16 en base64), como pide PowerShell, para que las comillas lleguen tal cual.
        let utf16: Vec<u8> = LIST.encode_utf16().flat_map(u16::to_le_bytes).collect();
        let encoded = base64::engine::general_purpose::STANDARD.encode(utf16);
        let Ok(output) = Command::new("powershell")
            .args(["-NoProfile", "-NonInteractive", "-EncodedCommand", &encoded])
            .creation_flags(CREATE_NO_WINDOW)
            .output()
        else {
            return Leftovers::None;
        };
        let text = String::from_utf8_lossy(&output.stdout);
        let processes: Vec<_> = text.lines().filter_map(parse).collect();
        match decide(&processes, game_dir) {
            None => Leftovers::StillOpen,
            Some(pids) if pids.is_empty() => Leftovers::None,
            Some(pids) => {
                for pid in &pids {
                    let _ = Command::new("taskkill")
                        .args(["/PID", &pid.to_string(), "/T", "/F"])
                        .creation_flags(CREATE_NO_WINDOW)
                        .output();
                }
                Leftovers::Closed(pids.len())
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn dir() -> PathBuf {
        PathBuf::from(r"C:\Users\Player\AppData\Roaming\FreedomClient\instances\abc")
    }

    fn process(pid: u32, window: bool, seconds: u64, game_dir: &str) -> Process {
        Process { pid, window, seconds, command: format!(r#""C:\Java\bin\javaw.exe" -Xmx4G net.fabricmc.loader.impl.launch.knot.KnotClient --gameDir {game_dir} --version x"#) }
    }

    #[test]
    fn parses_the_powershell_line() {
        let p = parse("1234\t0\t75\t\"javaw.exe\" --gameDir C:\\x\r\n").unwrap();
        assert_eq!(p.pid, 1234);
        assert!(!p.window);
        assert_eq!(p.seconds, 75);
        assert!(p.command.contains("--gameDir C:\\x"));
        assert!(parse("garbage").is_none());
    }

    #[test]
    fn closes_only_old_windowless_games_of_this_profile() {
        let mine = r"C:/Users/Player/AppData/Roaming/FreedomClient/instances/ABC";
        let processes = [process(1, false, 300, mine), process(2, false, 10, mine), process(3, false, 300, r"C:\other\instance")];
        assert_eq!(decide(&processes, &dir()), Some(vec![1]));
    }

    /// En Windows, el script de PowerShell de verdad: sin un juego de esa carpeta no hay nada que cerrar.
    #[cfg(windows)]
    #[test]
    fn lists_the_processes_on_windows() {
        assert_eq!(close_hidden(Path::new(r"C:\no\such\freedomclient\instance")), Leftovers::None);
    }

    #[test]
    fn leaves_everything_when_the_game_is_really_open() {
        let mine = r"C:\Users\Player\AppData\Roaming\FreedomClient\instances\abc";
        let processes = [process(1, false, 300, mine), process(2, true, 600, mine)];
        assert_eq!(decide(&processes, &dir()), None);
    }
}
