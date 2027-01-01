#!/bin/sh
# Runs the test plan with the settings from the environment (see ../.env) and writes the raw
# results and an HTML report to /results/<time>.
#
#   run.sh             more and more users (products-load.jmx)
#   run.sh capacity    more and more requests per second (capacity.sh, products-capacity.jmx)
#   run.sh by-name     the same, but only searches by name (capacity.sh, products-by-name.jmx)
#   run.sh bestsellers the same, but only bestsellers (capacity.sh, bestsellers.jmx)
#   run.sh burst [label]    many users for a short time (burst.sh, products-by-name.jmx)
set -eu

case "${1:-users}" in
    users) ;;
    capacity | by-name | bestsellers) exec sh /plans/capacity.sh "$1" ;;
    burst) exec sh /plans/burst.sh "${2:-}" ;;
    *) echo "Unknown test '$1'. Use 'capacity', 'by-name', 'bestsellers', 'burst', or nothing for the test with users." >&2; exit 2 ;;
esac

steps=$(( (MAX_USERS - START_USERS + STEP_USERS - 1) / STEP_USERS + 1 ))
out="/results/$(date -u +%Y%m%d-%H%M%S)"
mkdir -p "$out"
started=$(date +%s)

{
    echo "users:      $START_USERS to $MAX_USERS, +$STEP_USERS every $STEP_SECONDS s ($steps steps, about $((steps * STEP_SECONDS)) s)"
    echo "think time: $THINK_TIME_MIN_MS ms + up to $THINK_TIME_RANDOM_MS ms"
    echo "mix:        list $PERCENT_LIST %, get $PERCENT_GET %, by name $PERCENT_NAME %, write $PERCENT_WRITE %"
    if [ "$MAX_P99_MS" -gt 0 ]; then
        echo "stop:       p99 above $MAX_P99_MS ms over $P99_WINDOW_SECONDS s, checked after $P99_WARMUP_SECONDS s of warm-up"
    fi
    echo "products:   $SEED_PRODUCTS"
    echo "app:        $APP_SETTINGS"
} | tee "$out/settings.txt"

/opt/jmeter/bin/jmeter -n -t /plans/products-load.jmx \
    -l "$out/results.jtl" -j "$out/jmeter.log" -e -o "$out/report" \
    -Jhost="$TARGET_HOST" -Jport="$TARGET_PORT" \
    -Jstart_users="$START_USERS" -Jstep_users="$STEP_USERS" \
    -Jstep_seconds="$STEP_SECONDS" -Jmax_users="$MAX_USERS" \
    -Jthink_min_ms="$THINK_TIME_MIN_MS" -Jthink_random_ms="$THINK_TIME_RANDOM_MS" \
    -Jtimeout_ms="$TIMEOUT_MS" -Jproducts="$SEED_PRODUCTS" \
    -Jpercent_list="$PERCENT_LIST" -Jpercent_get="$PERCENT_GET" \
    -Jpercent_name="$PERCENT_NAME" -Jpercent_write="$PERCENT_WRITE" \
    -Jmax_p99_ms="$MAX_P99_MS" -Jp99_window_seconds="$P99_WINDOW_SECONDS" \
    -Jp99_warmup_seconds="$P99_WARMUP_SECONDS" -Jstop_file="$out/stopped.txt" \
    -Jrequests_file="$out/requests.txt" -Jrequest_samples="$REQUEST_SAMPLES" \
    -Jmetrics_host=otel-collector -Jbackend_graphite.send_interval=5 \
    -Jhttpclient.reset_state_on_thread_group_iteration=false \
    -Jjmeter.reportgenerator.overall_granularity=5000

echo
if [ -f "$out/stopped.txt" ]; then
    cat "$out/stopped.txt"
fi
echo "Report:    loadtest$out/report/index.html"
if [ -f "$out/requests.txt" ]; then
    echo "Requests:  loadtest$out/requests.txt"
fi
# With 30 s before and after, so that the graphs show the whole run
echo "Dashboard: http://localhost:$GRAFANA_PORT/d/eshop-load-test?from=$((started - 30))000&to=$(($(date +%s) + 30))000" | tee "$out/dashboard.txt"
echo "The other containers keep running. Look at the dashboard before you run 'docker compose down'."
