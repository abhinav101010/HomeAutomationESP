#!/usr/bin/env bash
# =============================================================================
# HomeAutomationESP - Local Development Runner
# =============================================================================
# Sources .env (if present) and starts the Spring Boot backend with the local
# profile. Intended for local development only.
#
# Usage:
#   cp .env.example .env        # create .env if you haven't already
#   ./dev-run.sh
# =============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

if [[ -f .env ]]; then
  echo "[INFO] Loading environment from .env"
  # shellcheck disable=SC1090
  set -a
  source .env
  set +a
else
  echo "[WARN] .env not found. Copy .env.example to .env and fill in values."
  echo "[WARN] Proceeding with defaults (may fail if secrets are required)."
fi

export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-local}"

echo "[INFO] Starting backend with profile: $SPRING_PROFILES_ACTIVE"
cd backend
./gradlew bootRun
