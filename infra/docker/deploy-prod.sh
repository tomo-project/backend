#!/usr/bin/env bash
set -euo pipefail

release=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
deploy_root="$HOME/.local/share/tomo"
current="$deploy_root/current"

exec 9>"$deploy_root/deploy.lock"
flock 9
previous=$(readlink -f "$current" || true)

compose() {
  local dir=$1
  shift
  if [[ -f "$dir/api.env" ]]; then
    local -x API_ENV_FILE="$dir/api.env"
  fi
  API_IMAGE=$(cat "$dir/image") docker compose \
    --env-file /etc/tomo/compose.env -f "$dir/infra/docker/compose.prod.yaml" "$@"
}

wait_healthy() {
  local dir=$1 body
  for ((attempt = 1; attempt <= 30; attempt++)); do
    if body=$(compose "$dir" exec -T nginx wget -T 3 -qO- http://api:8081/actuator/health 2>/dev/null) &&
      [[ "$body" =~ \"status\"[[:space:]]*:[[:space:]]*\"UP\" ]]; then
      return 0
    fi
    sleep 5
  done
  return 1
}

test -s "$release/api.env"
compose "$release" config --quiet
docker image load --input "$release/api-image.tar"
image=$(cat "$release/image")
test "$(docker image inspect "$image" --format '{{.Id}}')" = "$(cat "$release/image-id")"
rm -f -- "$release/api-image.tar"
compose "$release" pull nginx redis rabbitmq prometheus grafana
if compose "$release" up -d --pull never && wait_healthy "$release"; then
  ln -sfn "$release" "$current.next"
  mv -Tf "$current.next" "$current"
  exit 0
fi

compose "$release" ps >&2 || true
if [[ -n "$previous" && -f "$previous/image" ]]; then
  compose "$previous" up -d --pull never
  wait_healthy "$previous"
else
  compose "$release" down
fi
exit 1
