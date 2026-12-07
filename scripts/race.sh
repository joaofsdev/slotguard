#!/usr/bin/env bash
# The double-booking race, live: RACE_N customers try to book the same slot at the same instant.
# Exactly one must get 201; the others get 409 slot-already-taken. Exits non-zero otherwise.
#
# It creates its own throwaway data through the public API (one provider with a 30-minute offering
# and availability every day, plus RACE_N customers) and books the first free slot of tomorrow.
# That data stays in the target environment, like the k6 load test's.
#
# Usage:
#   scripts/race.sh            # prepare, then fire
#   scripts/race.sh prepare    # only create the accounts and pick the slot (saved in RACE_STATE)
#   scripts/race.sh fire       # only fire, from the saved state (a recording can hide the setup);
#                              # a BASE_URL given to fire must be the prepared one
# Environment: BASE_URL (default http://localhost:8080), RACE_N (default 20),
#              RACE_STATE (default ${TMPDIR:-/tmp}/slotguard-race.state).
#
# Needs bash, curl 7.68+ (all bookings go out from one curl process with --parallel-immediate, so
# they are not spread out by process start-up) and GNU or BSD date.
#
# Each booking has its own HTTP/1.1 connection (like separate customers, instead of HTTP/2 streams
# sharing one connection) and at most 30 s. A booking that gets no HTTP response in that time, or
# whose connection fails, is shown as "No response": on a small instance (Render's free plan has 0.1
# CPU) some may. The verdict rests on the 201s and on the provider's agenda, never on those.
set -euo pipefail

BASE_URL_GIVEN="${BASE_URL:-}" # empty when the caller did not set it
BASE_URL="${BASE_URL:-http://localhost:8080}"
API="${BASE_URL%/}/api/v1"
RACE_N="${RACE_N:-20}"
RACE_STATE="${RACE_STATE:-${TMPDIR:-/tmp}/slotguard-race.state}"
ZONE="America/Sao_Paulo"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

fail() {
    echo "race: $*" >&2
    exit 1
}

# A path curl can open from inside its config file. Only Git Bash on Windows needs a change: its curl
# is a Windows program, and paths written in a file are not translated for it.
native_path() {
    if command -v cygpath > /dev/null; then cygpath -m "$1"; else echo "$1"; fi
}

# call METHOD PATH [TOKEN] [BODY]: sets STATUS and BODY.
call() {
    local method=$1 path=$2 token=${3:-} body=${4:-}
    local args=(-sS -X "$method" -H 'Content-Type: application/json' -o "$WORK/body" -w '%{http_code}')
    if [[ -n $token ]]; then
        args+=(-H "Authorization: Bearer $token")
    fi
    if [[ -n $body ]]; then
        args+=(--data-binary "$body")
    fi
    STATUS=$(curl "${args[@]}" "$API$path") || fail "cannot reach $API$path"
    BODY=$(cat "$WORK/body")
}

# field NAME JSON: the first string value of "NAME", or nothing if there is none.
field() {
    { grep -o "\"$1\":\"[^\"]*\"" <<< "$2" || true; } | head -n 1 | cut -d '"' -f 4
}

# register_and_login ROLE EMAIL [EXTRA_JSON]: prints the access token.
register_and_login() {
    local role=$1 email=$2 extra=${3:-}
    call POST /auth/register "" "{\"email\":\"$email\",\"password\":\"$PASSWORD\",\"role\":\"$role\",\
\"name\":\"Race $role\"$extra}"
    [[ $STATUS == 201 ]] || fail "register $email answered $STATUS: $BODY"
    call POST /auth/login "" "{\"email\":\"$email\",\"password\":\"$PASSWORD\"}"
    [[ $STATUS == 200 ]] || fail "login $email answered $STATUS: $BODY"
    field accessToken "$BODY"
}

tomorrow() {
    TZ=$ZONE date -d tomorrow +%F 2> /dev/null || TZ=$ZONE date -v+1d +%F
}

prepare() {
    local run provider_token offering_id day token
    run="$(date +%s)$RANDOM"
    PASSWORD="race-$run-password" # throwaway accounts, not a secret
    printf 'Preparing 1 provider and %s customers at %s ' "$RACE_N" "$BASE_URL"

    provider_token=$(register_and_login PROVIDER "race-$run@example.com" \
        ",\"timeZone\":\"$ZONE\",\"slug\":\"race-$run\"")
    local windows=""
    for day in MONDAY TUESDAY WEDNESDAY THURSDAY FRIDAY SATURDAY SUNDAY; do
        windows+="${windows:+,}{\"dayOfWeek\":\"$day\",\"start\":\"08:00\",\"end\":\"20:00\"}"
    done
    call PUT /providers/me/availability "$provider_token" "{\"windows\":[$windows]}"
    [[ $STATUS == 200 ]] || fail "availability answered $STATUS: $BODY"
    call POST /providers/me/offerings "$provider_token" "{\"name\":\"Race\",\"durationMinutes\":30,\"price\":\"10.00\"}"
    [[ $STATUS == 201 ]] || fail "offering answered $STATUS: $BODY"
    offering_id=$(field id "$BODY")

    {
        echo "API=$API"
        echo "PROVIDER_TOKEN=$provider_token"
        echo "OFFERING_ID=$offering_id"
    } > "$RACE_STATE"
    for ((i = 1; i <= RACE_N; i++)); do
        token=$(register_and_login CUSTOMER "race-$run-customer-$i@example.com")
        echo "CUSTOMER_TOKEN=$token" >> "$RACE_STATE"
        printf '.'
    done

    day=$(tomorrow)
    call GET "/providers/race-$run/slots?offeringId=$offering_id&date=$day"
    [[ $STATUS == 200 ]] || fail "slots answered $STATUS: $BODY"
    [[ -n $(field startAt "$BODY") ]] || fail "no free slot on $day"
    {
        echo "SLOT_START=$(field startAt "$BODY")"
        echo "SLOT_END=$(field endAt "$BODY")"
        echo "SLOT_LOCAL=$day $(field localStart "$BODY")"
    } >> "$RACE_STATE"
    echo " ready"
}

fire() {
    [[ -f $RACE_STATE ]] || fail "no saved state in $RACE_STATE: run '$0 prepare' first"
    local provider_token offering_id slot_start slot_end slot_local
    API=$(grep '^API=' "$RACE_STATE" | cut -d= -f2-)
    # fire always uses the prepared target. A BASE_URL given here must be that target, so a command
    # line that names an environment (as in the recorded GIF) is never shown hitting another one.
    if [[ -n $BASE_URL_GIVEN && "${BASE_URL_GIVEN%/}/api/v1" != "$API" ]]; then
        fail "prepared against ${API%/api/v1}, not $BASE_URL_GIVEN: run '$0 prepare' with this BASE_URL"
    fi
    provider_token=$(grep '^PROVIDER_TOKEN=' "$RACE_STATE" | cut -d= -f2-)
    offering_id=$(grep '^OFFERING_ID=' "$RACE_STATE" | cut -d= -f2-)
    slot_start=$(grep '^SLOT_START=' "$RACE_STATE" | cut -d= -f2-)
    slot_end=$(grep '^SLOT_END=' "$RACE_STATE" | cut -d= -f2-)
    slot_local=$(grep '^SLOT_LOCAL=' "$RACE_STATE" | cut -d= -f2-)
    local tokens=()
    mapfile -t tokens < <(grep '^CUSTOMER_TOKEN=' "$RACE_STATE" | cut -d= -f2-)
    local n=${#tokens[@]}

    # One curl config with one transfer per customer, all started at once.
    local config="$WORK/bookings.curl" i
    : > "$config"
    for ((i = 0; i < n; i++)); do
        ((i > 0)) && echo "next" >> "$config"
        cat >> "$config" << EOF
url = "$API/bookings"
http1.1
max-time = 30
request = "POST"
header = "Content-Type: application/json"
header = "Authorization: Bearer ${tokens[$i]}"
data = "{\"offeringId\":\"$offering_id\",\"startAt\":\"$slot_start\"}"
output = "$(native_path "$WORK/response-$i")"
write-out = "%{http_code} %{filename_effective}\n"
EOF
    done

    echo "Firing $n simultaneous bookings for the same slot ($slot_local $ZONE)..."
    # curl exits non-zero when any booking got no response; those are counted below, not fatal.
    curl -s --parallel --parallel-immediate --parallel-max "$n" -K "$config" > "$WORK/codes" || true

    # One line per booking: the status and, for a refusal, its problem code ("409 slot-already-taken").
    # Status 000 means no HTTP response (timeout or connection error), so there is no body to read.
    local code file type
    while read -r code file; do
        type=""
        if [[ $code != 000 && -f $file ]]; then
            type=$(field type "$(cat "$file")")
        fi
        echo "$code ${type##*:}"
    done < <(tr -d '\r' < "$WORK/codes") > "$WORK/results" # curl on Windows ends lines with \r\n
    local created conflicts conflict_codes no_response
    created=$(grep -c '^201' "$WORK/results" || true)
    conflicts=$(grep -c '^409' "$WORK/results" || true)
    conflict_codes=$(grep '^409' "$WORK/results" | cut -d ' ' -f 2 | sort -u | paste -sd ',' - || true)
    no_response=$((n - $(grep -c '^[1-9]' "$WORK/results" || true)))

    printf '201 Created   x %s\n' "$created"
    printf '409 Conflict  x %s%s\n' "$conflicts" "${conflict_codes:+   (${conflict_codes//,/, })}"
    # Anything else (a 503 temporarily-unavailable, say) is shown, never hidden.
    { grep '^[1-9]' "$WORK/results" || true; } | { grep -v '^201\|^409' || true; } | sort | uniq -c \
        | awk '{printf "%-14sx %s   (%s)\n", $2, $1, $3}'
    if ((no_response > 0)); then
        printf 'No response   x %s   (timeout or connection error)\n' "$no_response"
    fi

    # Ask the provider's agenda how many bookings the slot really has.
    call GET "/providers/me/bookings?from=$slot_start&to=$slot_end&size=100" "$provider_token"
    [[ $STATUS == 200 ]] || fail "reading the provider's bookings answered $STATUS: $BODY"
    local confirmed
    confirmed=$(grep -o '"status":"CONFIRMED"' <<< "$BODY" | wc -l | tr -d ' ')
    echo "Confirmed bookings for the slot: $confirmed"

    [[ $created == 1 && $confirmed == 1 ]] || fail "expected exactly 1 x 201 and 1 confirmed booking"
}

case "${1:-all}" in
    prepare) prepare ;;
    fire) fire ;;
    all) prepare && fire ;;
    *) fail "unknown command '$1' (use prepare, fire or nothing)" ;;
esac
