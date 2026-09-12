use std::fs;
use std::path::{Path, PathBuf};
use std::process::Command as StdCommand;

use assert_cmd::Command;
use predicates::prelude::*;

const SCRIPT: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/scripts/privacy-check.sh");

struct TempRepo {
    dir: PathBuf,
}

impl TempRepo {
    fn new(label: &str) -> Self {
        let unique = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .expect("clock is after the epoch")
            .as_nanos();
        let dir = std::env::temp_dir().join(format!(
            "blustroke-privacy-{}-{label}-{unique}",
            std::process::id()
        ));
        fs::create_dir_all(&dir).expect("create temp repo");
        git(&dir, &["init", "-q"]);
        git(&dir, &["config", "user.email", "test@example.invalid"]);
        git(&dir, &["config", "user.name", "privacy test"]);
        TempRepo { dir }
    }

    fn write(&self, name: &str, contents: &str) {
        fs::write(self.dir.join(name), contents).expect("write fixture");
    }

    fn commit(&self) {
        git(&self.dir, &["add", "-A"]);
        git(&self.dir, &["commit", "-qm", "fixture"]);
    }
}

impl Drop for TempRepo {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.dir);
    }
}

fn git(dir: &Path, args: &[&str]) {
    let status = StdCommand::new("git")
        .current_dir(dir)
        .args(args)
        .status()
        .expect("run git");
    assert!(status.success(), "git {args:?} failed");
}

fn check(repo: &TempRepo) -> assert_cmd::assert::Assert {
    Command::new("bash").arg(SCRIPT).arg(&repo.dir).assert()
}

#[test]
fn fails_on_a_tracked_recording() {
    let repo = TempRepo::new("wav");
    repo.write("voice.wav", "RIFF....WAVE");
    repo.commit();
    check(&repo)
        .failure()
        .stderr(predicate::str::contains("voice.wav"))
        .stderr(predicate::str::contains("audio/capture"));
}

#[test]
fn fails_on_a_tracked_bluetooth_address() {
    let repo = TempRepo::new("mac");
    let mac = ["DE:AD:BE:EF", "12:34"].join(":");
    repo.write("notes.txt", &format!("pair with {mac}\n"));
    repo.commit();
    check(&repo)
        .failure()
        .stderr(predicate::str::contains("notes.txt"));
}

#[test]
fn fails_on_a_tracked_adb_serial() {
    let repo = TempRepo::new("adb");
    let serial = ["0123", "4567", "89AB", "CDEF"].join("");
    repo.write("cmd.txt", &format!("adb -s {serial} shell getprop\n"));
    repo.commit();
    check(&repo)
        .failure()
        .stderr(predicate::str::contains("cmd.txt"));
}

#[test]
fn fails_on_a_tracked_nordic_device_id() {
    let repo = TempRepo::new("nordic");
    let device_id = ["00:11:22:33", "44:55:66:77"].join(":");
    repo.write("nrf.txt", &format!("device id {device_id}\n"));
    repo.commit();
    check(&repo)
        .failure()
        .stderr(predicate::str::contains("nrf.txt"));
}

#[test]
fn passes_on_a_clean_repo_with_allowlisted_values() {
    let repo = TempRepo::new("clean");
    repo.write(
        "notes.txt",
        "synthetic pair 00:00:00:00:00:00 and AA:BB:CC:DD:EE:FF\n",
    );
    repo.write("logcat.txt", "adb logcat -s BlustrokeProbe\n");
    repo.commit();
    check(&repo).success();
}
