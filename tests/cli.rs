use assert_cmd::Command;
use predicates::prelude::*;

#[test]
fn type_dry_run_prints_the_frame() {
    Command::cargo_bin(env!("CARGO_PKG_NAME"))
        .expect("binary should build")
        .args(["type", "hello", "--dry-run"])
        .assert()
        .success()
        .stdout(predicate::str::contains("06 00 01 68 65 6c 6c 6f"));
}

#[test]
fn reports_version() {
    Command::cargo_bin(env!("CARGO_PKG_NAME"))
        .expect("binary should build")
        .arg("--version")
        .assert()
        .success()
        .stdout(predicate::str::contains(env!("CARGO_PKG_VERSION")));
}

#[test]
#[ignore = "needs the dongle powered and advertising"]
fn types_on_a_real_dongle() {
    Command::cargo_bin(env!("CARGO_PKG_NAME"))
        .expect("binary should build")
        .args(["type", "hello"])
        .assert()
        .success();
}
