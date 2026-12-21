#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../tools/workflow"

./gradlew spotlessApply
./gradlew test
./gradlew build
