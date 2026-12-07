#!/usr/bin/env bash
# Run the Android Gradle wrapper from the repo root.
set -euo pipefail

cd android && ./gradlew "$@"
