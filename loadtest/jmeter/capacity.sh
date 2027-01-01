#!/bin/sh
# Finds the most requests per second the app can handle. Started by run.sh, settings from ../.env.
#
#   capacity.sh capacity    all requests, mixed (products-capacity.jmx)
#   capacity.sh by-name     only searches by name (products-by-name.jmx)
#   capacity.sh bestsellers only bestsellers (bestsellers.jmx)
set -eu

if [ "$MAX_P99_MS" -le 0 ]; then
    echo "The capacity test needs a limit: set MAX_P99_MS above 0." >&2
    exit 2
fi
if [ "$CAPACITY_STEP_RPS" -le 0 ] || [ "$CAPACITY_MAX_RPS" -lt "$CAPACITY_STEP_RPS" ]; then
    echo "CAPACITY_STEP_RPS must be above 0 and not above CAPACITY_MAX_RPS." >&2
    exit 2
fi

steps=$((CAPACITY_MAX_RPS / CAPACITY_STEP_RPS))
max_rps=$((steps * CAPACITY_STEP_RPS))
test=${1:-capacity}
# per_100: 100 rounds send this many requests
case "$test" in
    capacity)
        plan=products-capacity.jmx
        # A write is three requests
        per_100=$((PERCENT_LIST + PERCENT_GET + PERCENT_NAME + 3 * PERCENT_WRITE))
        mix="list $PERCENT_LIST %, get $PERCENT_GET %, by name $PERCENT_NAME %, write $PERCENT_WRITE %"
        ;;
    by-name)
        plan=products-by-name.jmx
        per_100=100
        mix="only searches by name"
        ;;
    bestsellers)
        if [ "$SEED_SALES" -le 0 ]; then
            echo "The bestsellers need sales: set SEED_SALES, for example to 1000000." >&2
            exit 2
        fi
        plan=bestsellers.jmx
        per_100=100
        mix="only bestsellers of 10 categories"
        ;;
    *) echo "Unknown capacity test '$test'." >&2; exit 2 ;;
esac

out="/results/$(date -u +%Y%m%d-%H%M%S)-$test"
mkdir -p "$out"

max_in_flight=$CAPACITY_MAX_IN_FLIGHT
. /plans/common.sh

{
    echo "test:       $test"
    echo "load:       $CAPACITY_STEP_RPS to $max_rps requests/s, +$CAPACITY_STEP_RPS every $CAPACITY_STEP_SECONDS s ($steps steps, at most $((steps * CAPACITY_STEP_SECONDS)) s)"
    echo "warm-up:    $CAPACITY_WARMUP_SECONDS s with $CAPACITY_STEP_RPS requests/s"
    echo "mix:        $mix"
    echo "limits:     p99 $MAX_P99_MS ms, $MAX_ERROR_PERCENT % failed"
    echo "products:   $SEED_PRODUCTS"
    echo "sales:      $SEED_SALES"
    echo "app:        $APP_SETTINGS"
} | tee "$out/settings.txt"

if [ "$CAPACITY_WARMUP_SECONDS" -gt 0 ]; then
    echo
    echo "Warm-up, not measured"
    warmup_started=$(date +%s)
    run_plan "$CAPACITY_STEP_RPS" 1 "$CAPACITY_WARMUP_SECONDS" 0 warmup
    wait_until_idle "the requests of the warm-up"
    warmup_finished=$(date +%s)
    mark_phase "Warm-up" warmup "$warmup_started" "$warmup_finished"
fi

echo
echo "Measurement"
started=$(date +%s)
run_plan "$max_rps" "$steps" $((steps * CAPACITY_STEP_SECONDS)) "$MAX_P99_MS" results -e -o "$out/report" \
    -Jrequests_file="$out/requests.txt" -Jrequest_samples="$REQUEST_SAMPLES"

echo
if [ -f "$out/stopped.txt" ]; then
    cat "$out/stopped.txt"
    echo
fi
java -cp "/opt/jmeter/lib/*:/opt/jmeter/lib/ext/*" groovy.ui.GroovyMain /plans/capacity.groovy "$out/results.jtl" \
    "$CAPACITY_STEP_RPS" "$steps" "$CAPACITY_STEP_SECONDS" "$MAX_P99_MS" "$MAX_ERROR_PERCENT" > "$out/capacity.txt"
cat "$out/capacity.txt"
echo
echo "Report:    loadtest$out/report/index.html"
if [ -f "$out/requests.txt" ]; then
    echo "Requests:  loadtest$out/requests.txt"
fi
echo
# The requests that were still open at the end belong to the test too
wait_until_idle "the requests of the test"
finished=$(date +%s)
mark_phase "Real test" measurement "$started" "$finished"
{
    echo "Real test: $(dashboard_url "$started" "$finished")"
    if [ "$CAPACITY_WARMUP_SECONDS" -gt 0 ]; then
        echo "Warm-up:   $(dashboard_url "$warmup_started" "$warmup_finished")"
    fi
} | tee "$out/dashboard.txt"
echo "The other containers keep running. Look at the dashboard before you run 'docker compose down'."
