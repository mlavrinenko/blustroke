use anyhow::Result;
use blustroke::{parse_key, parse_mods};
use clap::{Parser, Subcommand};

/// Bluetooth dongle keystroke passthrough
#[derive(Parser)]
#[command(version, about)]
struct Cli {
    #[command(subcommand)]
    command: Command,
}

#[derive(Subcommand)]
enum Command {
    /// Send one or more text snapshots to the dongle
    Type {
        /// Text snapshots to type, in order; later ones correct earlier ones
        #[arg(required = true)]
        text: Vec<String>,
        /// Print the encoded frames instead of using the radio
        #[arg(long)]
        dry_run: bool,
    },
    /// Send one key chord: modifiers held while a single key is pressed
    Chord {
        /// Modifiers, comma-separated: ctrl, shift, alt, gui/super, ralt/altgr, none
        #[arg(value_parser = parse_mods)]
        mods: proto::Mods,
        /// Key: a US letter or digit, a named key (enter, space, ...), none for a
        /// modifier-only chord, or 0xNN
        #[arg(value_parser = parse_key)]
        key: u8,
        /// Print the encoded frame instead of using the radio
        #[arg(long)]
        dry_run: bool,
    },
}

fn main() -> Result<()> {
    env_logger::init();

    let cli = Cli::parse();
    match cli.command {
        Command::Type { text, dry_run } => blustroke::type_text(&text, dry_run)?,
        Command::Chord { mods, key, dry_run } => blustroke::chord(mods, key, dry_run)?,
    }

    Ok(())
}
