use std::collections::VecDeque;
use std::fs;
use std::path::{Path, PathBuf};

const EXCLUDED_DIRS: &[&str] = &[
    ".git",
    "build",
    "node_modules",
    "target",
    ".gradle",
    ".idea",
    ".venv",
    "__pycache__",
    ".cxx",
    "dist",
];

fn is_excluded_dir(name: &str) -> bool {
    EXCLUDED_DIRS.contains(&name)
}

fn push_bounded_candidate<T: Ord>(candidates: &mut Vec<T>, item: T, limit: usize) {
    if candidates.len() < limit {
        candidates.push(item);
        return;
    }
    if let Some((worst_idx, _)) = candidates.iter().enumerate().max_by(|a, b| a.1.cmp(&b.1)) {
        if item < candidates[worst_idx] {
            candidates[worst_idx] = item;
        }
    }
}

/// Fast BFS workspace file & directory searcher with ignored-directory pruning and relevance ranking.
/// Returns newline-delimited relative paths (up to `max_results`).
pub fn search_workspace_files(
    root: &str,
    query: &str,
    max_depth: usize,
    max_results: usize,
) -> String {
    let root_path = Path::new(root);
    if !root_path.is_dir() {
        return String::new();
    }

    let max_depth = max_depth.clamp(1, 10);
    let max_results = max_results.clamp(1, 200);
    const MAX_ENTRIES_VISITED: usize = 12_000;
    const CANDIDATE_POOL_CAP: usize = 256;

    let q = query.trim().to_lowercase();
    let allow_dot = q.starts_with('.') || q.contains("/.");

    let mut visited = 0usize;
    let mut queue: VecDeque<(PathBuf, String, usize)> = VecDeque::new();
    queue.push_back((root_path.to_path_buf(), String::new(), 0));

    if q.is_empty() {
        let mut results: Vec<(usize, u8, String, String)> = Vec::new();
        let pool_cap = max_results.saturating_mul(4).max(32);

        while let Some((dir, prefix, depth)) = queue.pop_front() {
            if visited >= MAX_ENTRIES_VISITED || depth >= max_depth {
                continue;
            }
            let Ok(entries) = fs::read_dir(&dir) else {
                continue;
            };
            let entry_depth = depth + 1;
            for entry in entries.flatten() {
                if visited >= MAX_ENTRIES_VISITED {
                    break;
                }
                let Ok(ft) = entry.file_type() else {
                    continue;
                };
                if ft.is_symlink() {
                    continue;
                }
                let name_os = entry.file_name();
                let Some(name) = name_os.to_str() else {
                    continue;
                };
                if name.starts_with('.') || (ft.is_dir() && is_excluded_dir(name)) {
                    continue;
                }
                visited += 1;

                let rel = if prefix.is_empty() {
                    name.to_string()
                } else {
                    format!("{}/{}", prefix, name)
                };
                let is_dir_rank = if ft.is_dir() { 1u8 } else { 0u8 };
                push_bounded_candidate(
                    &mut results,
                    (entry_depth, is_dir_rank, rel.to_lowercase(), rel.clone()),
                    pool_cap,
                );

                if ft.is_dir() && entry_depth < max_depth {
                    queue.push_back((entry.path(), rel, entry_depth));
                }
            }
        }

        results.sort();
        return results
            .into_iter()
            .take(max_results)
            .map(|(_, _, _, rel)| rel)
            .collect::<Vec<_>>()
            .join("\n");
    }

    let mut candidates: Vec<(u8, usize, u8, usize, String, String)> = Vec::new();
    while let Some((dir, prefix, depth)) = queue.pop_front() {
        if visited >= MAX_ENTRIES_VISITED || depth >= max_depth {
            continue;
        }
        let Ok(entries) = fs::read_dir(&dir) else {
            continue;
        };
        let entry_depth = depth + 1;
        for entry in entries.flatten() {
            if visited >= MAX_ENTRIES_VISITED {
                break;
            }
            let Ok(ft) = entry.file_type() else {
                continue;
            };
            if ft.is_symlink() {
                continue;
            }
            let name_os = entry.file_name();
            let Some(name) = name_os.to_str() else {
                continue;
            };
            if (!allow_dot && name.starts_with('.')) || (ft.is_dir() && is_excluded_dir(name)) {
                continue;
            }
            visited += 1;

            let rel = if prefix.is_empty() {
                name.to_string()
            } else {
                format!("{}/{}", prefix, name)
            };
            let name_lower = name.to_lowercase();
            let rel_lower = rel.to_lowercase();

            let score = if name_lower == q {
                Some(0u8)
            } else if name_lower.starts_with(&q) {
                Some(1u8)
            } else if name_lower.contains(&q) {
                Some(2u8)
            } else if rel_lower.contains(&q) {
                Some(3u8)
            } else {
                None
            };

            if let Some(s) = score {
                let is_dir_rank = if ft.is_dir() { 1u8 } else { 0u8 };
                push_bounded_candidate(
                    &mut candidates,
                    (s, entry_depth, is_dir_rank, rel.len(), rel_lower, rel.clone()),
                    CANDIDATE_POOL_CAP,
                );
            }

            if ft.is_dir() && entry_depth < max_depth {
                queue.push_back((entry.path(), rel, entry_depth));
            }
        }
    }

    candidates.sort();
    candidates
        .into_iter()
        .take(max_results)
        .map(|(_, _, _, _, _, rel)| rel)
        .collect::<Vec<_>>()
        .join("\n")
}

/// Resolves `path_or_name` inside `root` up to `max_depth` using breadth-first traversal.
/// Prefers exact direct/relative suffix match, falling back to shallowest case-insensitive basename match.
pub fn resolve_file_in_root(root: &str, path_or_name: &str, max_depth: usize) -> Option<String> {
    let root_path = Path::new(root);
    if !root_path.is_dir() {
        return None;
    }

    let trimmed = path_or_name
        .trim()
        .trim_matches('"')
        .trim_matches('\'')
        .trim();
    if trimmed.is_empty() {
        return None;
    }

    let mut norm = trimmed.replace('\\', "/");
    while let Some(stripped) = norm.strip_prefix("./") {
        norm = stripped.to_string();
    }
    let norm = norm.trim_matches('/');
    if norm.is_empty() {
        return None;
    }

    let direct = root_path.join(norm);
    if direct.is_file() {
        return Some(direct.to_string_lossy().into_owned());
    }

    let max_depth = max_depth.clamp(1, 12);
    const MAX_VISITED: usize = 25_000;

    let norm_segments: Vec<&str> = norm.split('/').filter(|s| !s.is_empty()).collect();
    let target_name = norm_segments.last()?.to_lowercase();
    let allow_dot_dirs = norm_segments
        .iter()
        .any(|s| s.starts_with('.') && *s != "." && *s != "..");
    let suffix_pattern = format!("/{}", norm);

    let mut visited = 0usize;
    let mut first_basename_match: Option<String> = None;
    let mut queue: VecDeque<(PathBuf, String, usize)> = VecDeque::new();
    queue.push_back((root_path.to_path_buf(), String::new(), 0));

    while let Some((dir, prefix, depth)) = queue.pop_front() {
        if visited >= MAX_VISITED || depth >= max_depth {
            continue;
        }
        let Ok(entries) = fs::read_dir(&dir) else {
            continue;
        };
        let entry_depth = depth + 1;
        for entry in entries.flatten() {
            if visited >= MAX_VISITED {
                break;
            }
            let Ok(ft) = entry.file_type() else {
                continue;
            };
            if ft.is_symlink() {
                continue;
            }
            let name_os = entry.file_name();
            let Some(name) = name_os.to_str() else {
                continue;
            };
            visited += 1;

            let rel = if prefix.is_empty() {
                name.to_string()
            } else {
                format!("{}/{}", prefix, name)
            };

            if ft.is_dir() {
                if !allow_dot_dirs && name.starts_with('.') {
                    continue;
                }
                if is_excluded_dir(name) && !norm_segments.contains(&name) {
                    continue;
                }
                if entry_depth < max_depth {
                    queue.push_back((entry.path(), rel, entry_depth));
                }
                continue;
            }

            if ft.is_file() {
                if rel == norm || rel.ends_with(&suffix_pattern) {
                    return Some(entry.path().to_string_lossy().into_owned());
                }
                if first_basename_match.is_none() && name.to_lowercase() == target_name {
                    first_basename_match = Some(entry.path().to_string_lossy().into_owned());
                }
            }
        }
    }

    first_basename_match
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn make_temp_workspace(prefix: &str) -> PathBuf {
        let ts = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir = std::env::temp_dir().join(format!("agy_ws_{}_{}", prefix, ts));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn search_prunes_excluded_dirs_and_ranks_exact_over_prefix_and_contains() {
        let root = make_temp_workspace("rank");
        fs::create_dir_all(root.join(".git/objects")).unwrap();
        fs::create_dir_all(root.join("node_modules/pkg")).unwrap();
        fs::create_dir_all(root.join("build/intermediates")).unwrap();
        fs::create_dir_all(root.join("target/debug")).unwrap();
        fs::create_dir_all(root.join("src/main/utils")).unwrap();

        fs::write(root.join(".git/objects/config.kt"), "ignored").unwrap();
        fs::write(root.join("node_modules/pkg/config.kt"), "ignored").unwrap();
        fs::write(root.join("build/intermediates/config.kt"), "ignored").unwrap();
        fs::write(root.join("target/debug/config.kt"), "ignored").unwrap();
        fs::write(root.join("src/my_config_helper.kt"), "contains").unwrap();
        fs::write(root.join("src/config_loader.kt"), "prefix").unwrap();
        fs::write(root.join("src/main/utils/config"), "exact").unwrap();

        let root_str = root.to_str().unwrap();
        let out = search_workspace_files(root_str, "config", 6, 15);
        let lines: Vec<&str> = out.lines().collect();

        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0], "src/main/utils/config");
        assert_eq!(lines[1], "src/config_loader.kt");
        assert_eq!(lines[2], "src/my_config_helper.kt");
        assert!(!out.contains(".git"));
        assert!(!out.contains("node_modules"));
        assert!(!out.contains("build/"));
        assert!(!out.contains("target/"));

        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn search_respects_max_depth_and_handles_empty_query() {
        let root = make_temp_workspace("depth");
        fs::create_dir_all(root.join("a/b/c")).unwrap();
        fs::write(root.join("top.md"), "1").unwrap();
        fs::write(root.join("a/mid.md"), "2").unwrap();
        fs::write(root.join("a/b/c/deep.md"), "3").unwrap();

        let root_str = root.to_str().unwrap();
        let depth2 = search_workspace_files(root_str, "md", 2, 10);
        assert!(depth2.contains("top.md"));
        assert!(depth2.contains("a/mid.md"));
        assert!(!depth2.contains("deep.md"));

        let all = search_workspace_files(root_str, "", 4, 10);
        assert!(all.lines().count() >= 3);

        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn resolve_prefers_exact_suffix_over_shallower_basename_match() {
        let root = make_temp_workspace("resolve");
        fs::create_dir_all(root.join("other")).unwrap();
        fs::create_dir_all(root.join("app/src/feature")).unwrap();
        fs::create_dir_all(root.join(".git")).unwrap();

        fs::write(root.join("other/Main.kt"), "other").unwrap();
        fs::write(root.join("app/src/feature/Main.kt"), "target").unwrap();
        fs::write(root.join(".git/HEAD"), "ref: refs/heads/main").unwrap();

        let root_str = root.to_str().unwrap();

        let resolved_suffix = resolve_file_in_root(root_str, "feature/Main.kt", 8).unwrap();
        assert!(resolved_suffix.ends_with("app/src/feature/Main.kt"));

        let resolved_base = resolve_file_in_root(root_str, "main.kt", 8).unwrap();
        assert!(resolved_base.ends_with("other/Main.kt"));

        let resolved_direct = resolve_file_in_root(root_str, ".git/HEAD", 8).unwrap();
        assert!(resolved_direct.ends_with(".git/HEAD"));

        assert_eq!(resolve_file_in_root(root_str, "missing.rs", 8), None);

        let _ = fs::remove_dir_all(&root);
    }

    #[cfg(unix)]
    #[test]
    fn search_skips_circular_symlinks_safely() {
        use std::os::unix::fs::symlink;

        let root = make_temp_workspace("symlink");
        fs::create_dir_all(root.join("sub")).unwrap();
        fs::write(root.join("sub/real.txt"), "ok").unwrap();
        let _ = symlink(&root, root.join("sub/loop"));

        let root_str = root.to_str().unwrap();
        let out = search_workspace_files(root_str, "real", 6, 10);
        assert_eq!(out, "sub/real.txt");
        assert!(resolve_file_in_root(root_str, "real.txt", 6).is_some());

        let _ = fs::remove_dir_all(&root);
    }
}
