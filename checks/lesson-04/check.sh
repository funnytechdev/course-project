#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export MSYS_NO_PATHCONV=1
project="cvmatch-l04-${RANDOM}-$$"
dc=(docker compose -p "$project" --env-file .env.example -f compose.yaml -f checks/lesson-04/fixture.compose.yaml)
trap '"${dc[@]}" down -v' EXIT
"${dc[@]}" up -d --wait db ds
# The clean-volume initializer has just run. Recreate the lesson 03 CHECK and
# leave an existing row behind before the new backend first opens this volume.
"${dc[@]}" exec -T db psql -v ON_ERROR_STOP=1 -U edu_user -d edu_course <<'SQL'
ALTER TABLE analyses DROP CONSTRAINT analyses_score_sources,
    ADD CHECK (score_source = 'random-v1');
INSERT INTO users (email, password_hash) VALUES ('learner-a@example.invalid', 'fixture');
INSERT INTO analyses (user_id,resume_text,vacancy_text,result,score_source)
    VALUES (1,'Учебный текст','Архивная вакансия','{"score":42}','random-v1');
SQL
export SEED_PASSWORD=synthetic-lesson04-check
"${dc[@]}" build backend frontend
"${dc[@]}" run --rm --no-deps -e SEED_PASSWORD backend seed
"${dc[@]}" up -d --wait backend frontend
route() { "${dc[@]}" exec -T -e SEED_PASSWORD frontend node /checks/route.mjs "$1"; }
route initial
"${dc[@]}" stop ds
route offline
"${dc[@]}" up -d --wait ds
route restored
endpoint=$("${dc[@]}" port backend 8080)
printf '%s\n%s\n' "$SEED_PASSWORD" "$SEED_PASSWORD" | \
    BASE_URL="http://$endpoint" ENV_FILE=.env.example COMPOSE_PROJECT_NAME="$project" bash checks/lesson-02/smoke.sh
