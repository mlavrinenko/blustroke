use anyhow::Result;
use clap::Parser;

/// Bluetooth dongle keystroke passthrough
#[derive(Parser)]
#[command(version, about)]
struct Cli {
    /// Name to greet
    #[arg(default_value = "blustroke")]
    name: String,
}

fn main() -> Result<()> {
    env_logger::init();

    let cli = Cli::parse();
    blustroke::greet(&cli.name)?;

    Ok(())
}
