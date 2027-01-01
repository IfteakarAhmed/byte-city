#!/usr/bin/env bash
# Usage: scripts/run-problem.sh <problem> [seconds per city minute]
set -euo pipefail
cd "$(dirname "$0")/.."

usage() { echo "usage: $0 <problem> [seconds]" >&2; exit 2; }
[[ $# -ge 1 && $# -le 2 ]] || usage
problem=$1
seconds=${2:-}
[[ $problem =~ ^[A-Za-z0-9_-]+$ ]] || usage
[[ -z $seconds || $seconds =~ ^[0-9]+$ ]] || usage
[[ -f .env ]] || { echo "no .env file" >&2; exit 1; }

env_value() {
  sed -n "s/^$1=//p" .env | tail -n 1 | tr -d '\r' | sed -e 's/^"\(.*\)"$/\1/' -e "s/^'\(.*\)'\$/\1/"
}
city_url=$(env_value CITY_URL)
city_key=$(env_value CITY_KEY)
[[ -n $city_url && -n $city_key ]] || { echo "CITY_URL and CITY_KEY must be set in .env" >&2; exit 1; }

# The Test Runner runs in Docker, so it reaches this machine by another name.
team_url=${TEAM_URL:-http://host.docker.internal:8080/events}
body="{\"problem\":\"$problem\",\"team_url\":\"$team_url\"${seconds:+,\"seconds_per_minute\":$seconds}}"

# The key goes through stdin so it does not show in the process list.
printf 'Authorization: Bearer %s\n' "$city_key" |
  curl -sS -X POST "${city_url%/}/v1/runs" -H @- -H 'Content-Type: application/json' \
    -d "$body" -w '\nHTTP %{http_code}\n'
