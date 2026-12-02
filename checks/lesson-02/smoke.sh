#!/usr/bin/env bash
# Lesson 02 smoke check against the running stack (docker compose up + seed).
#
#   bash checks/lesson-02/smoke.sh
#
# Asks for the passwords of learner-a and learner-b with hidden input (read -s);
# they are sent to curl through stdin, never through arguments, and never printed.
# Two cookie jars (A and B) live in a private temporary directory that is removed
# on exit. One step (expired token) shortens a session in PostgreSQL through
# `docker compose exec db psql`; everything else is plain HTTP.
# Exit code: 0 if every check passed, 1 otherwise.
set -u

BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ENV_FILE="${ENV_FILE:-.env}"
LEARNER_A="learner-a@example.invalid"
LEARNER_B="learner-b@example.invalid"

command -v curl >/dev/null || { echo "smoke: curl is required" >&2; exit 1; }
if command -v sha256sum >/dev/null; then SHA256="sha256sum"; else SHA256="shasum -a 256"; fi

umask 077
WORK="$(mktemp -d)" || exit 1
trap 'rm -rf "$WORK"' EXIT
cd "$WORK" || exit 1

read -r -s -p "Пароль learner-a: " PASS_A; echo >&2
read -r -s -p "Пароль learner-b: " PASS_B; echo >&2
if [ -z "$PASS_A" ] || [ -z "$PASS_B" ]; then echo "smoke: пароли не введены" >&2; exit 1; fi

passed=0; failed=0
ok()   { passed=$((passed + 1)); printf 'PASS  %s — %s\n' "$1" "$2"; }
bad()  { failed=$((failed + 1)); printf 'FAIL  %s — %s\n' "$1" "$2"; }

# http <jar|-> <curl args...>: sets STATUS, BODY (file "body"), HEADERS (file "headers").
http() {
  local jar="$1"; shift
  local cookies=()
  [ "$jar" != "-" ] && cookies=(-b "$jar" -c "$jar")
  STATUS="$(curl -sS -o body -D headers -w '%{http_code}' ${cookies[@]+"${cookies[@]}"} "$@" 2>curl.err)" || STATUS="000"
}

error_code() { grep -o '"code":"[^"]*"' body | head -1 | cut -d'"' -f4; }
header()     { grep -i "^$1:" headers | head -1 | cut -d' ' -f2- | tr -d '\r'; }
json_field() { grep -o "\"$1\":\"[^\"]*\"" body | head -1 | cut -d'"' -f4; }

# expect <title> <status> [error code]
expect() {
  local title="$1" want_status="$2" want_code="${3:-}"
  local got_code=""; [ -n "$want_code" ] && got_code="$(error_code)"
  if [ "$STATUS" = "$want_status" ] && [ "$got_code" = "$want_code" ]; then
    ok "$title" "$STATUS${want_code:+ $want_code}"
  else
    bad "$title" "ожидалось $want_status${want_code:+ $want_code}, получено $STATUS${got_code:+ $got_code}"
  fi
}

# login <jar|-> <email> <password>: the JSON body goes through stdin.
login() {
  local jar="$1" email="$2" password="$3" escaped
  escaped="$(printf '%s' "$password" | sed 's/\\/\\\\/g; s/"/\\"/g')"
  # A here-string keeps http in this shell (a pipe would run it in a subshell).
  http "$jar" -X POST "$BASE_URL/api/v1/auth/login" -H 'Content-Type: application/json' --data-binary @-     <<<"$(printf '{"email":"%s","password":"%s"}' "$email" "$escaped")"
}

# create <jar> <file> [vacancy]
create() {
  http "$1" -X POST "$BASE_URL/api/v1/analyses" \
    -F "resume_file=@$2;filename=resume.txt;type=text/plain" \
    --form-string "vacancy_text=${3:-СИНТЕТИЧЕСКАЯ ВАКАНСИЯ. Junior: Java, PostgreSQL, Docker.}"
}

body_without_request_id() { sed 's/"request_id":"[^"]*"//' body; }

# ---- test files (synthetic) ----
cp "$ROOT/testdata/resume.txt" resume.txt
head -c 204800 /dev/zero | tr '\0' 'a' > big-file.txt          # 200 KiB > 128 KiB file limit
head -c 614400 /dev/zero | tr '\0' 'a' > huge-body.txt         # 600 KiB > 512 KiB request limit
printf '%%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n' > fake.txt
: > empty.txt
printf ' \n\t  \r\n' > blank.txt

echo "Проверка $BASE_URL"

http - "$BASE_URL/health"
expect "GET /health" 200

# ---- login ----
login - "$LEARNER_A" "wrong-${PASS_A}-wrong"
expect "1. неверный пароль" 401 invalid_login
body_without_request_id > wrong-password.json
login - "nobody-$RANDOM@example.invalid" "wrong-${PASS_A}-wrong"
expect "1. несуществующий пользователь" 401 invalid_login
body_without_request_id > unknown-user.json
if cmp -s wrong-password.json unknown-user.json; then ok "1. тела ответов совпадают (кроме request_id)" "равны"
else bad "1. тела ответов совпадают (кроме request_id)" "различаются"; fi

http - -X POST "$BASE_URL/api/v1/auth/login" -H 'Content-Type: application/json' --data-binary '{"email":' 
expect "битый JSON" 400 invalid_input
http - -X POST "$BASE_URL/api/v1/auth/login" -H 'Content-Type: text/plain' --data-binary 'x'
expect "вход не JSON (415 от Spring)" 415 unsupported_media_type

login jar_a "$LEARNER_A" "$PASS_A"
expect "вход learner-a" 200
# Cookie lives SESSION_TTL + one day of expired-session retention, so a browser still sends
# an expired cookie and gets 401 token_expired; validity itself is checked only by the server.
MAX_AGE="$(header Set-Cookie | grep -o 'Max-Age=[0-9]*' | cut -d= -f2)"
if [ -n "$MAX_AGE" ] && [ "$MAX_AGE" -gt 86400 ]; then ok "cookie живёт дольше сеанса" "Max-Age=$MAX_AGE с (срок сеанса + сутки)"
else bad "cookie живёт дольше сеанса" "Max-Age=${MAX_AGE:-нет}"; fi
login jar_b "$LEARNER_B" "$PASS_B"
expect "вход learner-b" 200
if [ "$STATUS" != 200 ]; then echo "smoke: без входа дальнейшие проверки бессмысленны" >&2; exit 1; fi

# ---- access ----
http - "$BASE_URL/api/v1/me"
expect "2. без токена: GET /me" 401 unauthorized
if [ -n "$(header X-Request-ID)" ] && [ "$(header Cache-Control)" = "no-store" ]; then
  ok "X-Request-ID и Cache-Control: no-store в ответе-ошибке" "есть"
else bad "X-Request-ID и Cache-Control: no-store в ответе-ошибке" "нет"; fi
create - resume.txt
expect "2. без токена: POST /analyses" 401 unauthorized
http jar_a "$BASE_URL/api/v1/me"
expect "GET /me learner-a" 200

# ---- analyses ----
create jar_a resume.txt
expect "POST /analyses learner-a (201 с результатом)" 201
FIRST_ID="$(json_field analysis_id)"
create jar_a resume.txt
expect "8. повтор того же анализа: новая запись" 201
SECOND_ID="$(json_field analysis_id)"
if [ -n "$FIRST_ID" ] && [ -n "$SECOND_ID" ] && [ "$FIRST_ID" != "$SECOND_ID" ]; then
  ok "8. у повтора другой analysis_id" "разные"
else bad "8. у повтора другой analysis_id" "одинаковые или пустые"; fi
http jar_a "$BASE_URL/api/v1/analyses"
expect "GET /analyses learner-a" 200
http jar_a "$BASE_URL/api/v1/analyses/$FIRST_ID"
expect "GET /analyses/{id} владелец" 200
http jar_b "$BASE_URL/api/v1/analyses/$FIRST_ID"
expect "4. чужой анализ (learner-b)" 403 forbidden
http jar_a "$BASE_URL/api/v1/analyses/abc"
expect "неверный id" 400 invalid_id
http jar_a "$BASE_URL/api/v1/analyses/999999999999"
expect "несуществующий анализ" 404 not_found

create jar_a big-file.txt
expect "5. файл больше 128 КиБ" 413 invalid_file
create jar_a huge-body.txt
expect "5. тело запроса больше 512 КиБ" 413 payload_too_large
create jar_a fake.txt
expect "6. PDF с расширением .txt" 415 unsupported_file
create jar_a empty.txt
expect "7. пустой файл" 422 empty_file
create jar_a blank.txt
expect "7. файл из одних пробелов" 422 empty_file

# ---- Spring's own errors ----
http jar_a "$BASE_URL/api/v1/nothing-here"
expect "неизвестный путь (404 от Spring)" 404 not_found
http jar_a -X DELETE "$BASE_URL/api/v1/me"
expect "неверный метод (405 от Spring)" 405 method_not_allowed

# ---- 3. expired token: shorten one fresh session of learner-b in the database ----
login jar_x "$LEARNER_B" "$PASS_B"
expect "3. отдельный вход learner-b для проверки истечения" 200
TOKEN="$(awk -F'\t' '$6 == "edu_session" { print $7 }' jar_x | tail -1)"
TOKEN_HASH="$(printf '%s' "$TOKEN" | $SHA256 | cut -d' ' -f1)"
unset TOKEN
UPDATED="$(cd "$ROOT" && MSYS_NO_PATHCONV=1 docker compose --env-file "$ENV_FILE" exec -T -e TOKEN_HASH="$TOKEN_HASH" db \
  sh -c 'PGPASSWORD="$POSTGRES_PASSWORD" psql -h 127.0.0.1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -qtA -v h="$TOKEN_HASH"' <<'SQL' 2>/dev/null
UPDATE sessions SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 minute'
WHERE token_hash = :'h' RETURNING 1;
SQL
)"
if [ "$UPDATED" = "1" ]; then
  http jar_x "$BASE_URL/api/v1/me"
  expect "3. истёкший токен" 401 token_expired
else
  bad "3. истёкший токен" "не удалось сократить сеанс через docker compose exec db"
fi

# ---- login limit (an account that does not exist, so nobody gets locked out) ----
GHOST="smoke-$RANDOM$RANDOM@example.invalid"
for _ in 1 2 3 4 5; do login - "$GHOST" "not-a-password"; done
expect "5 неудачных входов подряд" 401 invalid_login
login - "$GHOST" "not-a-password"
expect "лимит попыток" 429 too_many_attempts
if [ -n "$(header Retry-After)" ]; then ok "заголовок Retry-After" "$(header Retry-After) с"
else bad "заголовок Retry-After" "нет"; fi

# ---- session lifecycle ----
cp jar_a jar_old
login jar_a "$LEARNER_A" "$PASS_A"
expect "повторный вход learner-a" 200
http jar_old "$BASE_URL/api/v1/me"
expect "при входе прежний сеанс отозван" 401 unauthorized
http jar_a -X POST "$BASE_URL/api/v1/auth/logout"
expect "выход learner-a" 204
http jar_a "$BASE_URL/api/v1/me"
expect "после выхода" 401 unauthorized
http jar_b -X POST "$BASE_URL/api/v1/auth/logout"
expect "выход learner-b" 204

unset PASS_A PASS_B
echo
echo "Итог: пройдено $passed, ошибок $failed"
[ "$failed" -eq 0 ]
