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
    /// Send a text snapshot to the dongle
    Type {
        /// Text to type on the host
        text: String,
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
    }

    Ok(())
}
