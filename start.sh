#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# One-click launcher (optional, macOS/Linux/Git Bash)
#   Usage:
#     ./start.sh                    # load small sample data (default)
#     ./start.sh --profile large    # load 150k-scale data (sql/03-sample-data-large.sql)
#   1) check java / mvn / node / npm / mysql
#   2) run sql/01-schema.sql -> sql/02-init-data.sql -> sql/03-sample-data[-large].sql
#   3) start backend and frontend in the background
#
# Database password: MYSQL_PWD environment variable, otherwise masked prompt.
# No password is hard-coded. Re-runnable (IF NOT EXISTS + DELETE at the top).
# ---------------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

PROFILE="small"
while [ $# -gt 0 ]; do
    case "$1" in
        --profile|-Profile|-p)
            if [ $# -lt 2 ]; then
                echo "Missing value for $1 (expected small or large)" >&2
                exit 1
            fi
            PROFILE="$2"
            shift 2
            ;;
        --profile=*)
            PROFILE="${1#*=}"
            shift
            ;;
        *)
            echo "Unknown option: $1" >&2
            echo "Usage: $0 [--profile small|large]" >&2
            exit 1
            ;;
    esac
done
case "$PROFILE" in
    small|large) ;;
    *)
        echo "Invalid profile: $PROFILE (expected small or large)" >&2
        exit 1
        ;;
esac

for cmd in java mvn node npm mysql; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
        echo "Missing command: $cmd" >&2
        exit 1
    fi
done

if [ -z "${MYSQL_PWD:-}" ]; then
    read -r -s -p "MySQL root password (input hidden): " MYSQL_PWD
    echo
    export MYSQL_PWD
fi
if [ -z "${MYSQL_PWD:-}" ]; then
    echo "Empty MySQL password; export MYSQL_PWD or retry the prompt." >&2
    exit 1
fi

run_sql() {
    local file="$1"
    if [ ! -f "$ROOT/$file" ]; then
        echo "SQL file not found: $ROOT/$file" >&2
        exit 1
    fi
    echo "[sql] $file"
    mysql --default-character-set=utf8mb4 -u root -e "source \"$ROOT/$file\""
}

DATA_SQL="sql/03-sample-data.sql"
if [ "$PROFILE" = "large" ]; then
    DATA_SQL="sql/03-sample-data-large.sql"
fi
if [ ! -f "$ROOT/$DATA_SQL" ]; then
    echo "$DATA_SQL not found. Generate it first (see README.md / docs/deploy.md; generator profile: $PROFILE)." >&2
    exit 1
fi

echo "[data] profile=$PROFILE -> $DATA_SQL"
run_sql sql/01-schema.sql
run_sql sql/02-init-data.sql
run_sql "$DATA_SQL"

echo "[backend] mvn -f backend/pom.xml spring-boot:run"
mvn -f backend/pom.xml spring-boot:run &
BACKEND_PID=$!

if [ ! -d frontend/node_modules ]; then
    echo "[frontend] npm --prefix frontend install (first run)"
    npm --prefix frontend install
fi

echo "[frontend] npm --prefix frontend run dev"
npm --prefix frontend run dev &
FRONTEND_PID=$!

cleanup() {
    kill "$BACKEND_PID" "$FRONTEND_PID" 2>/dev/null || true
}
trap cleanup INT TERM

echo
echo "=== started ==="
echo "  Frontend : http://localhost:5173"
echo "  Backend  : http://localhost:8080/api/health"
echo "Press Ctrl+C to stop both services."

wait
