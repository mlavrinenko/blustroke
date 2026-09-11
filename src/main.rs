use anyhow::Result;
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
}

fn main() -> Result<()> {
    env_logger::init();

    let cli = Cli::parse();
    match cli.command {
        Command::Type { text, dry_run } => blustroke::type_text(&text, dry_run)?,
    }

    Ok(())
}
