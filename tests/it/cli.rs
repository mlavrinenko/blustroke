use assert_cmd::Command;
use predicates::prelude::*;

#[test]
fn type_dry_run_prints_reset_then_text() {
    Command::cargo_bin(env!("CARGO_PKG_NAME"))
        .expect("binary should build")
        .args(["type", "hello", "--dry-run"])
        .assert()
        .success()
        .stdout(
            predicate::str::contains("01 00 04\n")
                .and(predicate::str::contains("06 00 01 68 65 6c 6c 6f\n")),
        );
}

#[test]
fn type_dry_run_prints_reset_then_each_snapshot_in_order() {
    let expected = "\
01 00 04
03 00 01 68 69
09 00 01 68 69 20 61 67 61 69 6e
04 00 01 68 65 6c
";
    Command::cargo_bin(env!("CARGO_PKG_NAME"))
        .expect("binary should build")
        .args(["type", "hi", "hi again", "hel", "--dry-run"])
        .assert()
        .success()
        .stdout(predicate::str::diff(expected));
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
