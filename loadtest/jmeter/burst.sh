#!/bin/sh
# Sends the requests of many users at a constant rate for a short time, and counts how the app
# answered. Never stops early: the failures are what we want to see. Started by run.sh.
#
#   burst.sh [label]    the label becomes part of the name of the result folder
#
# Needs the settings in ../burst.env, see LNP/SCENARIO-001-db-pool-timeout.md.
set -eu

if [ -z "$BURST_USERS" ]; then
    echo "The settings of the burst are missing. Set COMPOSE_ENV_FILES=.env,burst.env first." >&2
    exit 2
fi
label=${1:-}
case "$label" in *[!A-Za-z0-9-]*) echo "Use only letters, digits and '-' in the label." >&2; exit 2 ;; esac

rps=$((BURST_USERS / BURST_USER_PAUSE_SECONDS))
if [ "$rps" -lt 1 ]; then
    echo "BURST_USERS / BURST_USER_PAUSE_SECONDS must be at least 1 request per second." >&2
    exit 2
fi

test=burst${label:+-$label}
plan=products-by-name.jmx
per_100=100
max_in_flight=$BURST_MAX_IN_FLIGHT
out="/results/$(date -u +%Y%m%d-%H%M%S)-$test"
mkdir -p "$out"
. /plans/common.sh

{
    echo "test:       $test"
    echo "load:       $BURST_USERS users, each one search every $BURST_USER_PAUSE_SECONDS s = $rps requests/s, for $BURST_SECONDS s"
    echo "warm-up:    $BURST_WARMUP_SECONDS s with $BURST_WARMUP_RPS requests/s"
    echo "timeout:    JMeter waits $TIMEOUT_MS ms for a response"
    echo "products:   $SEED_PRODUCTS"
    echo "app:        $APP_SETTINGS"
} | tee "$out/settings.txt"

echo
echo "Warm-up, not measured"
warmup_started=$(date +%s)
run_plan "$BURST_WARMUP_RPS" 1 "$BURST_WARMUP_SECONDS" 0 warmup
wait_until_idle "the requests of the warm-up"
mark_phase "Warm-up" warmup "$warmup_started" "$(date +%s)"
timeouts='sum(hikaricp_connections_timeout_total{job="app"})'
timeouts_before=$(prometheus "$timeouts") || true

echo
echo "Burst"
started=$(date +%s)
run_plan "$rps" 1 "$BURST_SECONDS" 0 results -e -o "$out/report" \
    -Jrequests_file="$out/requests.txt" -Jrequest_samples="$REQUEST_SAMPLES"
echo
wait_until_idle "the requests of the burst"
finished=$(date +%s)
mark_phase "Real test" measurement "$started" "$finished"

# peak <metric>: the highest value during the burst
peak() {
    value=$(prometheus "max_over_time(sum($1{job=\"app\"})[$((finished - started))s:5s])") || true
    echo "${value:-unknown}"
}

# percentile <file with sorted times> <percent>
percentile() {
    awk -v p="$2" '{ t[NR] = $1 } END { i = int(NR * p / 100); if (i < NR * p / 100) i++; print t[i] }' "$1"
}

{
    echo "Planned: $((rps * BURST_SECONDS)) requests"
    echo
    printf '%-34s %8s %8s %8s %8s\n' "answer" requests "p50 ms" "p99 ms" "max ms"
    times=$(mktemp)
    # Only the first four columns are used: later ones can contain commas
    for code in $(awk -F, 'NR > 1 { print ($4 ~ /^[0-9]+$/) ? $4 : "none" }' "$out/results.jtl" | sort -u); do
        awk -F, -v code="$code" 'NR > 1 && (($4 ~ /^[0-9]+$/) ? $4 : "none") == code { print $2 }' \
            "$out/results.jtl" | sort -n > "$times"
        case "$code" in
            200) name="200 OK" ;;
            500) name="500 server error" ;;
            none) name="no answer (timeout or refused)" ;;
            *) name="$code" ;;
        esac
        printf '%-34s %8s %8s %8s %8s\n' "$name" "$(wc -l < "$times")" \
            "$(percentile "$times" 50)" "$(percentile "$times" 99)" "$(tail -n 1 "$times")"
    done
    rm -f "$times"
    echo
    timeouts_after=$(prometheus "$timeouts") || true
    if [ -n "$timeouts_before" ] && [ -n "$timeouts_after" ]; then
        echo "Gave up waiting for a connection:  $((timeouts_after - timeouts_before))"
    else
        echo "Gave up waiting for a connection:  unknown"
    fi
    echo "Highest values, measured every 5 s:"
    echo "  database connections in use:     $(peak hikaricp_connections_active)"
    echo "  waiting for a connection:        $(peak hikaricp_connections_pending)"
    echo "  busy Tomcat threads:             $(peak tomcat_threads_busy_threads)"
    echo "  waiting for a Tomcat thread:     $(peak tomcat_threads_queued_requests)"
} | tee "$out/burst.txt"
echo
echo "Dashboard: $(dashboard_url "$started" "$finished")" | tee "$out/dashboard.txt"
echo "Report:    loadtest$out/report/index.html"
