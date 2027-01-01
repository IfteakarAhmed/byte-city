#!/usr/bin/env bash
# Deploy Golden Hour to a remote VM over SSH + rsync.
# Usage: scripts/deploy.sh [--with-env] [--with-test] [--dir <remote-dir>] <ssh-host>
set -euo pipefail
cd "$(dirname "$0")/.."

usage() {
  cat >&2 <<'EOF'
Usage: scripts/deploy.sh [--with-env] [--with-test] [--dir <remote-dir>] <ssh-host>

Options:
  --with-env        Also copy local .env to the VM (omitted by default)
  --with-test       Start the optional "test" profile (Test Runner on 127.0.0.1:12027)
  --dir <path>      Remote directory on the VM (default: golden-hour)
  -h, --help        Show this help
EOF
  exit 2
}

copy_env=false
with_test=false
remote_dir="${DEPLOY_DIR:-golden-hour}"
host=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --with-env)
      copy_env=true
      shift
      ;;
    --with-test)
      with_test=true
      shift
      ;;
    --dir)
      [[ $# -ge 2 ]] || usage
      remote_dir=$2
      shift 2
      ;;
    -h|--help)
      usage
      ;;
    -*)
      echo "Unknown option: $1" >&2
      usage
      ;;
    *)
      [[ -z $host ]] || usage
      host=$1
      shift
      ;;
  esac
done

[[ -n $host ]] || usage

if $copy_env && [[ ! -f .env ]]; then
  echo "Error: --with-env requested, but local .env does not exist." >&2
  exit 1
fi

printf -v quoted_dir '%q' "$remote_dir"
ssh "$host" "mkdir -p -- $quoted_dir"

rsync -az --delete \
  --filter='P .env' \
  --exclude='.git/' \
  --exclude='.env' \
  --exclude='.env.*' \
  --exclude='bank-docs/' \
  --exclude='bank-docs.zip' \
  --exclude='docs/problem.pdf' \
  --exclude='node_modules/' \
  --exclude='frontend/dist/' \
  --exclude='frontend/*.tsbuildinfo' \
  --exclude='backend/target/' \
  --exclude='.DS_Store' \
  ./ "${host}:${remote_dir}/"

if $copy_env; then
  rsync -az --chmod=F600 .env "${host}:${remote_dir}/.env"
fi

compose_cmd="docker compose -f docker-compose.prod.yml"
if $with_test; then
  compose_cmd="${compose_cmd} --profile test"
fi

ssh "$host" "set -euo pipefail; cd -- $quoted_dir; test -f .env || { echo 'Missing .env on VM. Re-run with --with-env or create it first.' >&2; exit 1; }; ${compose_cmd} up -d --build"
