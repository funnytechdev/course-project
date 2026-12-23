#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export MSYS_NO_PATHCONV=1
unset POSTGRES_DB POSTGRES_USER POSTGRES_PASSWORD POSTGRES_PORT SESSION_TTL DB_HOST DB_PORT \
  RESUME_MAX_BYTES RESUME_FORMATS VITE_API_MODE VITE_API_BASE_URL API_PROXY_TARGET DS_TIMEOUT DS_BASE_URL DS_IMAGE
export MODE=${1:-fixture}
export SEED_PASSWORD="synthetic-l05-$RANDOM-$RANDOM"
project="cvmatch-l05-$RANDOM-$$"
dc=(docker compose -p "$project" --env-file .env.example -f compose.yaml -f checks/lesson-05/test.compose.yaml)
case "$MODE" in
  fixture) dc+=(-f checks/lesson-05/fixture.compose.yaml) ;;
  course)
    expected=sha256:c11a7d648fe7ef800620dd83dcb12a18811d3d319f8256d085e4d292c863848a
    [[ $(docker image inspect edu-ds-score:1.0.0 --format '{{.Id}}') == "$expected" ]] ||
      { echo "Course image missing or wrong ID. Course E2E NOT VERIFIED."; exit 2; } ;;
  *) echo "Usage: bash checks/lesson-05/check.sh [fixture|course] [--manual]"; exit 2 ;;
esac
echo "project=$project mode=$MODE"
"${dc[@]}" config --quiet
[[ -z $(docker ps -aq --filter "label=com.docker.compose.project=$project") ]]
[[ -z $(docker volume ls -q --filter "label=com.docker.compose.project=$project") ]]
stopped=0
runner=
cleanup() {
  set +e
  if [[ -n $runner ]]; then docker logs "$runner"; docker rm -f "$runner" >/dev/null; fi
  if (( stopped )); then "${dc[@]}" up -d --wait ds; fi
  "${dc[@]}" --profile check down -v --rmi local
}
trap cleanup EXIT
"${dc[@]}" build backend frontend browser
"${dc[@]}" up -d --wait db
"${dc[@]}" run --rm --no-deps -T -e SEED_PASSWORD backend seed
"${dc[@]}" up -d --wait backend frontend
probe() { "${dc[@]}" exec -T backend probe "$@"; }
probe
if probe -ds; then echo "Unexpected DS before startup"; exit 1; fi
"${dc[@]}" up -d --wait ds
ds=$("${dc[@]}" ps -q ds)
limits=$(docker inspect "$ds" --format '{{.HostConfig.NanoCpus}} {{.HostConfig.Memory}} {{.State.Health.Status}}')
echo "DS NanoCPUs bytes health: $limits"
[[ $limits == "1000000000 536870912 healthy" ]]
probe -ds

# The same browser stays open while Compose stops and restores the dependency.
wait_for() {
  for ((i=0; i<180; ++i)); do
    [[ $(docker inspect "$runner" --format '{{.State.Running}}') == true ]] || return 1
    if docker exec "$runner" test -f "/tmp/$1"; then return; fi
    sleep 1
  done
  echo "Timed out waiting for $1"; return 1
}
finish_browser() {
  wait_for audit
  "${dc[@]}" logs --no-color db backend frontend ds |
    docker exec -i "$runner" sh -c 'cat > /tmp/logs && touch /tmp/check'
  [[ $(docker wait "$runner") == 0 ]]
  docker logs "$runner"
  docker rm "$runner" >/dev/null
  runner=
}
runner=$("${dc[@]}" run -d --no-deps browser proxy)
wait_for online
stopped=1
if [[ ${2:-} == --manual ]]; then
  echo "Manual stop: ${dc[*]} stop ds"
  until [[ $(docker inspect "$ds" --format '{{.State.Running}}') == false ]]; do
    [[ $(docker inspect "$runner" --format '{{.State.Running}}') == true ]] || exit 1
    sleep 1
  done
else
  "${dc[@]}" stop ds
fi
probe
docker exec "$runner" touch /tmp/offline
wait_for failed
if [[ ${2:-} == --manual ]]; then
  echo "Manual restore: ${dc[*]} up -d --wait ds"
  until [[ $(docker inspect "$ds" --format '{{.State.Health.Status}} {{.State.Running}}') == 'healthy true' ]]; do
    [[ $(docker inspect "$runner" --format '{{.State.Running}}') == true ]] || exit 1
    sleep 1
  done
else
  "${dc[@]}" up -d --wait ds
fi
stopped=0
probe -ds
docker exec "$runner" touch /tmp/retry
finish_browser

dc+=(-f checks/lesson-05/cors.compose.yaml)
"${dc[@]}" up -d --wait --no-deps frontend
runner=$("${dc[@]}" run -d --no-deps browser cors)
finish_browser
echo "PASS lesson-05 mode=$MODE"
