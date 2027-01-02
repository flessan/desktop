//! Atomic JSON persistence for repositories, accounts, and preferences, plus
//! OS-native External Editor / External Shell detection and launchers.

use std::path::{Path, PathBuf};
use std::process::Command;

use crate::model::{ExternalEditor, ExternalShell, GitError, PersistedStore, Result};

/// Return the application data directory (e.g. `~/Library/Application Support/graft`).
pub fn app_data_dir() -> PathBuf {
    dirs::data_local_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("graft")
}

/// Load persisted store from disk (returning default on first launch).
pub fn load_store() -> PersistedStore {
    let mut store = std::fs::read_to_string(app_data_dir().join("store.json"))
        .ok()
        .and_then(|raw| serde_json::from_str::<PersistedStore>(&raw).ok())
        .unwrap_or_else(default_store);

    #[cfg(target_os = "android")]
    if let Some(home) = dirs::home_dir()
        && store.prefs.clone_base_dir == home.join("dev")
    {
        // Migrate only the old default. Keep any custom clone folder the user configured.
        store.prefs.clone_base_dir = PathBuf::from("/storage/emulated/0");
    }

    for repo in &mut store.repositories {
        repo.missing = !repo.path.exists();
    }

    store
}

fn default_store() -> PersistedStore {
    let mut store = PersistedStore::default();
    store.prefs.git_user_name = crate::git_exec::get_config(None, "user.name").unwrap_or_default();
    store.prefs.git_user_email =
        crate::git_exec::get_config(None, "user.email").unwrap_or_default();
    store
}

/// Atomically save store to disk via temp file + rename.
pub fn save_store(store: &PersistedStore) -> Result<()> {
    let dir = app_data_dir();
    std::fs::create_dir_all(&dir)?;

    let tmp_path = dir.join("store.json.tmp");
    let store_path = dir.join("store.json");
    std::fs::write(&tmp_path, serde_json::to_string_pretty(store)?)?;
    #[cfg(unix)]
    {
        // The store holds account tokens, so keep it private before it becomes the live file.
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(&tmp_path, std::fs::Permissions::from_mode(0o600))?;
    }
    #[cfg(windows)]
    {
        // Windows cannot rename over an existing file, so drop the old store first.
        if store_path.exists() {
            std::fs::remove_file(&store_path)?;
        }
    }
    std::fs::rename(&tmp_path, &store_path)?;

    Ok(())
}

/// Auto-detect installed code editors on the current OS (Cursor, VS Code, Zed, Xcode, etc.).
pub fn detect_external_editors() -> Vec<ExternalEditor> {
    detect_editors()
}

#[cfg(target_os = "windows")]
fn detect_editors() -> Vec<ExternalEditor> {
    struct Candidate {
        id: &'static str,
        name: &'static str,
        /// Executables checked on PATH, in launch preference order.
        binaries: &'static [&'static str],
        /// Installed executables as (environment variable, path below it).
        installs: &'static [(&'static str, &'static str)],
    }

    const CANDIDATES: &[Candidate] = &[
        Candidate {
            id: "cursor",
            name: "Cursor",
            binaries: &["cursor.cmd", "cursor.exe"],
            installs: &[("LOCALAPPDATA", r"Programs\cursor\Cursor.exe")],
        },
        Candidate {
            id: "vscode",
            name: "Visual Studio Code",
            binaries: &["code.cmd", "code.exe"],
            installs: &[
                ("LOCALAPPDATA", r"Programs\Microsoft VS Code\Code.exe"),
                ("PROGRAMFILES", r"Microsoft VS Code\Code.exe"),
            ],
        },
        Candidate {
            id: "zed",
            name: "Zed",
            binaries: &["zed.exe"],
            installs: &[],
        },
        Candidate {
            id: "sublime-text",
            name: "Sublime Text",
            binaries: &["subl.exe"],
            installs: &[("PROGRAMFILES", r"Sublime Text\subl.exe")],
        },
        Candidate {
            id: "windsurf",
            name: "Windsurf",
            binaries: &[],
            installs: &[("LOCALAPPDATA", r"Programs\Windsurf\Windsurf.exe")],
        },
        Candidate {
            id: "notepad-plus-plus",
            name: "Notepad++",
            binaries: &[],
            installs: &[("PROGRAMFILES", r"Notepad++\notepad++.exe")],
        },
        Candidate {
            id: "neovim",
            name: "Neovim",
            binaries: &["nvim.exe"],
            installs: &[],
        },
    ];

    let mut editors: Vec<ExternalEditor> = CANDIDATES
        .iter()
        .filter_map(|candidate| {
            let command = candidate
                .binaries
                .iter()
                .find(|binary| binary_on_path(binary))
                .map(|binary| binary.to_string())
                .or_else(|| installed_binary(candidate.installs))?;
            Some(ExternalEditor {
                id: candidate.id.to_string(),
                name: candidate.name.to_string(),
                command,
                bundle_id: None,
            })
        })
        .collect();

    if editors.is_empty() {
        editors.push(ExternalEditor {
            id: "system".to_string(),
            name: "Notepad".to_string(),
            command: "notepad.exe".to_string(),
            bundle_id: None,
        });
    }

    editors
}

#[cfg(not(target_os = "windows"))]
fn detect_editors() -> Vec<ExternalEditor> {
    struct Candidate {
        id: &'static str,
        name: &'static str,
        /// Executables checked on PATH and snap/Flatpak export directories.
        binaries: &'static [&'static str],
        /// Flatpak application IDs that install the same editor.
        flatpak: &'static [&'static str],
    }

    const CANDIDATES: &[Candidate] = &[
        Candidate {
            id: "cursor",
            name: "Cursor",
            binaries: &["cursor"],
            flatpak: &[],
        },
        Candidate {
            id: "vscode",
            name: "Visual Studio Code",
            binaries: &["code"],
            flatpak: &["com.visualstudio.code"],
        },
        Candidate {
            id: "zed",
            name: "Zed",
            binaries: &["zed", "zeditor"],
            flatpak: &["dev.zed.Zed"],
        },
        Candidate {
            id: "sublime-text",
            name: "Sublime Text",
            binaries: &["subl"],
            flatpak: &["com.sublimetext.Three"],
        },
        Candidate {
            id: "windsurf",
            name: "Windsurf",
            binaries: &["windsurf"],
            flatpak: &[],
        },
        Candidate {
            id: "intellij-idea",
            name: "IntelliJ IDEA",
            binaries: &["idea"],
            flatpak: &[
                "com.jetbrains.IntelliJ-IDEA-Community",
                "com.jetbrains.IntelliJ-IDEA-Ultimate",
            ],
        },
        Candidate {
            id: "webstorm",
            name: "WebStorm",
            binaries: &["webstorm"],
            flatpak: &["com.jetbrains.WebStorm"],
        },
        Candidate {
            id: "neovim",
            name: "Neovim",
            binaries: &["nvim"],
            flatpak: &[],
        },
        Candidate {
            id: "gedit",
            name: "gedit",
            binaries: &["gedit"],
            flatpak: &["org.gnome.gedit"],
        },
        Candidate {
            id: "kate",
            name: "Kate",
            binaries: &["kate"],
            flatpak: &["org.kde.kate"],
        },
    ];

    let mut editors: Vec<ExternalEditor> = CANDIDATES
        .iter()
        .filter_map(|candidate| {
            let command = candidate
                .binaries
                .iter()
                .chain(candidate.flatpak.iter())
                .find_map(|binary| linux_command(binary))?;
            Some(ExternalEditor {
                id: candidate.id.to_string(),
                name: candidate.name.to_string(),
                command,
                bundle_id: None,
            })
        })
        .collect();

    if editors.is_empty() {
        editors.push(ExternalEditor {
            id: "system".to_string(),
            name: "System Default".to_string(),
            command: "xdg-open".to_string(),
            bundle_id: None,
        });
    }

    editors
}

/// Auto-detect installed terminals/shells on the current OS (Ghostty, Warp, iTerm2, Terminal, etc.).
pub fn detect_external_shells() -> Vec<ExternalShell> {
    detect_shells()
}

#[cfg(target_os = "windows")]
fn detect_shells() -> Vec<ExternalShell> {
    struct Candidate {
        id: &'static str,
        name: &'static str,
        command: &'static str,
        /// Installed executables as (environment variable, path below it).
        installs: &'static [(&'static str, &'static str)],
    }

    const CANDIDATES: &[Candidate] = &[
        Candidate {
            id: "windows-terminal",
            name: "Windows Terminal",
            command: "wt.exe",
            installs: &[],
        },
        Candidate {
            id: "powershell",
            name: "PowerShell 7",
            command: "pwsh.exe",
            installs: &[],
        },
        Candidate {
            id: "git-bash",
            name: "Git Bash",
            command: "git-bash.exe",
            installs: &[("PROGRAMFILES", r"Git\git-bash.exe")],
        },
        Candidate {
            id: "wezterm",
            name: "WezTerm",
            command: "wezterm.exe",
            installs: &[],
        },
        Candidate {
            id: "alacritty",
            name: "Alacritty",
            command: "alacritty.exe",
            installs: &[],
        },
    ];

    let mut shells: Vec<ExternalShell> = CANDIDATES
        .iter()
        .filter_map(|candidate| {
            let command = if binary_on_path(candidate.command) {
                Some(candidate.command.to_string())
            } else {
                installed_binary(candidate.installs)
            }?;
            Some(ExternalShell {
                id: candidate.id.to_string(),
                name: candidate.name.to_string(),
                command,
            })
        })
        .collect();

    shells.push(ExternalShell {
        id: "windows-powershell".to_string(),
        name: "Windows PowerShell".to_string(),
        command: "powershell.exe".to_string(),
    });
    shells.push(ExternalShell {
        id: "command-prompt".to_string(),
        name: "Command Prompt".to_string(),
        command: "cmd.exe".to_string(),
    });

    shells
}

#[cfg(not(target_os = "windows"))]
fn detect_shells() -> Vec<ExternalShell> {
    struct Candidate {
        id: &'static str,
        name: &'static str,
        command: &'static str,
    }

    const CANDIDATES: &[Candidate] = &[
        Candidate {
            id: "ghostty",
            name: "Ghostty",
            command: "ghostty",
        },
        Candidate {
            id: "warp",
            name: "Warp",
            command: "warp-terminal",
        },
        Candidate {
            id: "kitty",
            name: "kitty",
            command: "kitty",
        },
        Candidate {
            id: "alacritty",
            name: "Alacritty",
            command: "alacritty",
        },
        Candidate {
            id: "wezterm",
            name: "WezTerm",
            command: "wezterm",
        },
        Candidate {
            id: "gnome-terminal",
            name: "GNOME Terminal",
            command: "gnome-terminal",
        },
        Candidate {
            id: "konsole",
            name: "Konsole",
            command: "konsole",
        },
        Candidate {
            id: "xfce4-terminal",
            name: "Xfce Terminal",
            command: "xfce4-terminal",
        },
        Candidate {
            id: "foot",
            name: "foot",
            command: "foot",
        },
        Candidate {
            id: "xterm",
            name: "xterm",
            command: "xterm",
        },
    ];

    CANDIDATES
        .iter()
        .filter(|candidate| binary_on_path(candidate.command))
        .map(|candidate| ExternalShell {
            id: candidate.id.to_string(),
            name: candidate.name.to_string(),
            command: candidate.command.to_string(),
        })
        .collect()
}

fn binary_on_path(name: &str) -> bool {
    let Some(path) = std::env::var_os("PATH") else {
        return false;
    };

    std::env::split_paths(&path).any(|dir| dir.join(name).is_file())
}

#[cfg(target_os = "windows")]
fn installed_binary(installs: &[(&str, &str)]) -> Option<String> {
    installs.iter().find_map(|(root, relative)| {
        let root = std::env::var_os(root)?;
        let path = PathBuf::from(root).join(relative);
        path.is_file().then(|| path.to_string_lossy().into_owned())
    })
}

#[cfg(not(target_os = "windows"))]
fn linux_command(name: &str) -> Option<String> {
    if binary_on_path(name) {
        return Some(name.to_string());
    }

    let mut roots = vec![
        PathBuf::from("/var/lib/flatpak/exports/bin"),
        PathBuf::from("/snap/bin"),
    ];
    if let Some(home) = dirs::home_dir() {
        roots.push(home.join(".local/share/flatpak/exports/bin"));
    }

    roots
        .iter()
        .map(|root| root.join(name))
        .find(|path| path.is_file())
        .map(|path| path.to_string_lossy().into_owned())
}

/// Id of the user-configured editor or shell. Its command line is parsed at launch, not stored
/// as a single program path.
pub const CUSTOM_APP_ID: &str = "custom";

/// A command line split into its program and arguments.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CommandLine {
    pub program: String,
    pub args: Vec<String>,
}

/// Splits a command line on whitespace. Double quotes group words, so a path with spaces can be
/// quoted; backslashes stay literal, so Windows paths need no escaping.
pub fn parse_command_line(input: &str) -> std::result::Result<CommandLine, String> {
    let mut words = Vec::new();
    let mut word: Option<String> = None;
    let mut quoted = false;
    for ch in input.chars() {
        match ch {
            '"' => {
                quoted = !quoted;
                if word.is_none() {
                    word = Some(String::new());
                }
            }
            c if c.is_whitespace() && !quoted => {
                if let Some(done) = word.take() {
                    words.push(done);
                }
            }
            c => word.get_or_insert_with(String::new).push(c),
        }
    }
    if quoted {
        return Err("The command has an unmatched quotation mark.".into());
    }
    if let Some(done) = word {
        words.push(done);
    }
    let mut words = words.into_iter();
    let program = words
        .next()
        .filter(|program| !program.trim().is_empty())
        .ok_or_else(|| "Enter the path to an app, or a command on your PATH.".to_string())?;
    Ok(CommandLine {
        program,
        args: words.collect(),
    })
}

/// Finds the file a program names: a path (with `~/` expanded), or a command on the PATH.
pub fn resolve_program(program: &str) -> Option<PathBuf> {
    let expanded = match program.strip_prefix("~/") {
        Some(rest) => dirs::home_dir()?.join(rest),
        None => PathBuf::from(program),
    };
    if expanded.is_absolute() || program.contains('/') || program.contains('\\') {
        return expanded.is_file().then_some(expanded);
    }
    let path_var = std::env::var_os("PATH")?;
    let suffixes: &[&str] = if cfg!(windows) {
        &["", ".exe", ".cmd", ".bat", ".com"]
    } else {
        &[""]
    };
    std::env::split_paths(&path_var)
        .flat_map(|dir| {
            suffixes
                .iter()
                .map(move |suffix| dir.join(format!("{program}{suffix}")))
        })
        .find(|candidate| candidate.is_file())
}

/// Checks a command the user typed for the Custom editor or shell. Returns the file it runs, or
/// a message that says what to fix.
pub fn check_custom_command(input: &str) -> std::result::Result<PathBuf, String> {
    let line = parse_command_line(input)?;
    resolve_program(&line.program).ok_or_else(|| {
        format!(
            "“{}” wasn't found. Enter the full path to the app, or a command on your PATH.",
            line.program
        )
    })
}

/// Runs a Custom command, with `target` appended as the last argument when given, and in `cwd`
/// when given.
fn spawn_custom(command: &str, target: Option<&Path>, cwd: Option<&Path>) -> Result<()> {
    let line = parse_command_line(command).map_err(GitError::InvalidInput)?;
    let program = resolve_program(&line.program).ok_or_else(|| {
        GitError::InvalidInput(format!(
            "“{}” wasn't found. Check the Custom command in Preferences › Integrations.",
            line.program
        ))
    })?;
    let is_batch_script = program
        .extension()
        .and_then(|ext| ext.to_str())
        .is_some_and(|ext| ext.eq_ignore_ascii_case("cmd") || ext.eq_ignore_ascii_case("bat"));
    let mut process = if cfg!(windows) && is_batch_script {
        let mut shell = Command::new("cmd");
        shell.arg("/C").arg(&program);
        shell
    } else {
        Command::new(&program)
    };
    process.args(&line.args);
    if let Some(target) = target {
        process.arg(target);
    }
    if let Some(cwd) = cwd {
        process.current_dir(cwd);
    }
    process.spawn()?;
    Ok(())
}

/// Launch a file or directory in the chosen external editor.
pub fn open_in_editor(editor: &ExternalEditor, target: &Path) -> Result<()> {
    if editor.id == CUSTOM_APP_ID {
        return spawn_custom(&editor.command, Some(target), None);
    }

    #[cfg(target_os = "windows")]
    {
        let command = editor.command.to_ascii_lowercase();
        if command.ends_with(".cmd") || command.ends_with(".bat") {
            Command::new("cmd")
                .arg("/C")
                .arg(&editor.command)
                .arg(target)
                .spawn()?;
            return Ok(());
        }
    }

    Command::new(&editor.command).arg(target).spawn()?;
    Ok(())
}

/// Open a terminal window at `repo_path` in the chosen external shell.
pub fn open_in_shell(shell: &ExternalShell, repo_path: &Path) -> Result<()> {
    if shell.id == CUSTOM_APP_ID {
        return spawn_custom(&shell.command, None, Some(repo_path));
    }

    #[cfg(target_os = "windows")]
    {
        open_in_shell_windows(shell, repo_path)
    }

    #[cfg(not(target_os = "windows"))]
    {
        open_in_shell_linux(shell, repo_path)
    }
}

#[cfg(target_os = "windows")]
fn open_in_shell_windows(shell: &ExternalShell, repo_path: &Path) -> Result<()> {
    let command = Path::new(&shell.command)
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or(shell.command.as_str())
        .to_ascii_lowercase();

    match command.as_str() {
        "wt.exe" => {
            Command::new(&shell.command)
                .arg("-d")
                .arg(repo_path)
                .spawn()?;
        }
        "git-bash.exe" => {
            Command::new(&shell.command)
                .arg(format!("--cd={}", repo_path.display()))
                .spawn()?;
        }
        "pwsh.exe" | "powershell.exe" => {
            Command::new("cmd")
                .arg("/C")
                .arg("start")
                .arg("")
                .arg(&shell.command)
                .current_dir(repo_path)
                .spawn()?;
        }
        "cmd.exe" => {
            Command::new("cmd")
                .arg("/C")
                .arg("start")
                .arg("")
                .arg("/D")
                .arg(repo_path)
                .arg("cmd")
                .spawn()?;
        }
        _ => {
            Command::new(&shell.command)
                .current_dir(repo_path)
                .spawn()?;
        }
    }

    Ok(())
}

#[cfg(not(target_os = "windows"))]
fn open_in_shell_linux(shell: &ExternalShell, repo_path: &Path) -> Result<()> {
    let command = Path::new(&shell.command)
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or(shell.command.as_str());

    let mut process = Command::new(&shell.command);
    match command {
        "gnome-terminal" => {
            process.arg("--working-directory").arg(repo_path);
        }
        "konsole" => {
            process.arg("--workdir").arg(repo_path);
        }
        "kitty" => {
            process.arg("--directory").arg(repo_path);
        }
        "alacritty" | "ghostty" => {
            process.arg("--working-directory").arg(repo_path);
        }
        _ => {
            process.current_dir(repo_path);
        }
    }
    process.spawn()?;

    Ok(())
}

/// Reveal a file or directory in the system file manager.
pub fn reveal_in_file_manager(target: &Path) -> Result<()> {
    #[cfg(target_os = "windows")]
    {
        let mut command = Command::new("explorer.exe");
        if target.is_dir() {
            command.arg(target);
        } else {
            command.arg(format!("/select,{}", target.display()));
        }
        command.spawn()?;
        Ok(())
    }

    #[cfg(not(target_os = "windows"))]
    {
        let dir = if target.is_dir() {
            target
        } else {
            target.parent().unwrap_or(target)
        };
        Command::new("xdg-open").arg(dir).spawn()?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::{CommandLine, parse_command_line};

    #[test]
    fn splits_program_and_arguments() {
        assert_eq!(
            parse_command_line("code --reuse-window").unwrap(),
            CommandLine {
                program: "code".into(),
                args: vec!["--reuse-window".into()],
            }
        );
    }

    #[test]
    fn quotes_keep_spaces_and_backslashes_literal() {
        let line = parse_command_line(r#""C:\Program Files\Editor\editor.exe" -n"#).unwrap();
        assert_eq!(line.program, r"C:\Program Files\Editor\editor.exe");
        assert_eq!(line.args, vec!["-n".to_string()]);
    }

    #[test]
    fn rejects_empty_and_unmatched_input() {
        assert!(parse_command_line("   ").is_err());
        assert!(parse_command_line("\"unclosed path").is_err());
        assert!(parse_command_line("\"\" arg").is_err());
    }
}
