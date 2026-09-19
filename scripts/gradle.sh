#!/usr/bin/env bash
#
# Run the Android Gradle wrapper from the repo root. Gradle's project dir is
# `android/` and the wrapper lives there; the default shell carries JDK 17,
# Gradle 9.7.1 and the SDK.
set -euo pipefail

cd android && ./gradlew "$@"
