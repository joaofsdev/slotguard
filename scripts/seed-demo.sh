#!/usr/bin/env bash
# Creates the demo provider "demo-barber" through the public API, so a reviewer can book right away:
# a 30-minute "Haircut", available every day 08:00-20:00 in America/Sao_Paulo.
#
# Safe to run again: an existing account is reused (409 email-already-registered), the weekly
# availability is replaced with the same windows, and the offering is created only if missing.
#
# Usage:
#   DEMO_PROVIDER_PASSWORD='...' scripts/seed-demo.sh                      # local, http://localhost:8080
#   DEMO_PROVIDER_PASSWORD='...' BASE_URL=https://example.com scripts/seed-demo.sh
#
# Needs bash and curl. The password is read from the environment and sent on stdin, so it never
# appears in the repository or on curl's command line.
set -euo pipefail

: "${DEMO_PROVIDER_PASSWORD:?Set DEMO_PROVIDER_PASSWORD to the password of the demo provider (never commit it)}"

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL%/}/api/v1"
EMAIL="demo-barber@example.com"
SLUG="demo-barber"
OFFERING_NAME="Haircut"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# call METHOD PATH [TOKEN] [BODY]: sets STATUS and BODY. The token goes in a header file, the body on stdin.
call() {
    local method=$1 path=$2 token=${3:-} body=${4:-}
    local args=(-sS -X "$method" -H 'Content-Type: application/json' -o "$WORK/body" -w '%{http_code}')
    if [[ -n $token ]]; then
        printf 'Authorization: Bearer %s\n' "$token" > "$WORK/auth"
        args+=(-H "@$(native_path "$WORK/auth")")
    fi
    if [[ -n $body ]]; then
        args+=(--data-binary @-)
    fi
    STATUS=$(printf '%s' "$body" | curl "${args[@]}" "$API$path") || fail "cannot reach $API$path"
    BODY=$(cat "$WORK/body")
}

# field NAME JSON: the first string value of "NAME", or nothing (the JSON is flat where this is used).
field() {
    { grep -o "\"$1\":\"[^\"]*\"" <<< "$2" || true; } | head -n 1 | cut -d '"' -f 4
}

# JSON string literal, escaping backslashes and quotes (enough for a password typed by a person).
json_string() {
    printf '"%s"' "$(printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g')"
}

fail() {
    echo "seed-demo: $*" >&2
    exit 1
}

# A path curl can open after "@". Only Git Bash on Windows needs a change: its curl is a Windows
# program, and an argument starting with "@" is not translated for it.
native_path() {
    if command -v cygpath > /dev/null; then cygpath -m "$1"; else echo "$1"; fi
}

echo "Seeding the demo provider at $BASE_URL"

call POST /auth/register "" "{\"email\":\"$EMAIL\",\"password\":$(json_string "$DEMO_PROVIDER_PASSWORD"),\
\"role\":\"PROVIDER\",\"name\":\"Demo Barber\",\"timeZone\":\"America/Sao_Paulo\",\"slug\":\"$SLUG\"}"
case "$STATUS:$(field type "$BODY")" in
    201:*) echo "  provider $SLUG: created" ;;
    409:*email-already-registered) echo "  provider $SLUG: already exists" ;;
    409:*slug-already-taken) fail "the slug $SLUG belongs to another account" ;;
    *) fail "register answered $STATUS: $BODY" ;;
esac

call POST /auth/login "" "{\"email\":\"$EMAIL\",\"password\":$(json_string "$DEMO_PROVIDER_PASSWORD")}"
[[ $STATUS == 200 ]] || fail "login answered $STATUS (is DEMO_PROVIDER_PASSWORD the one used the first time?)"
TOKEN=$(field accessToken "$BODY")

WINDOWS=""
for day in MONDAY TUESDAY WEDNESDAY THURSDAY FRIDAY SATURDAY SUNDAY; do
    WINDOWS+="${WINDOWS:+,}{\"dayOfWeek\":\"$day\",\"start\":\"08:00\",\"end\":\"20:00\"}"
done
call PUT /providers/me/availability "$TOKEN" "{\"windows\":[$WINDOWS]}"
[[ $STATUS == 200 ]] || fail "availability answered $STATUS: $BODY"
echo "  availability: every day 08:00-20:00 (America/Sao_Paulo)"

# One offering per line, then the line of the offering with this name.
call GET /providers/me/offerings "$TOKEN"
[[ $STATUS == 200 ]] || fail "listing offerings answered $STATUS: $BODY"
EXISTING=$(tr '{' '\n' <<< "$BODY" | grep "\"name\":\"$OFFERING_NAME\"" || true)
if [[ -n $EXISTING ]]; then
    OFFERING_ID=$(field id "$EXISTING")
    echo "  offering $OFFERING_NAME: already exists"
else
    call POST /providers/me/offerings "$TOKEN" \
        "{\"name\":\"$OFFERING_NAME\",\"durationMinutes\":30,\"price\":\"50.00\"}"
    [[ $STATUS == 201 ]] || fail "creating the offering answered $STATUS: $BODY"
    OFFERING_ID=$(field id "$BODY")
    echo "  offering $OFFERING_NAME: created"
fi

echo
echo "Done. Public catalogue: $API/providers/$SLUG/offerings"
echo "Offering id ($OFFERING_NAME, 30 min): $OFFERING_ID"
