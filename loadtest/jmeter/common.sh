# Functions shared by capacity.sh and burst.sh, which load this file with ". /plans/common.sh".
# They set before: test, plan, per_100 (100 rounds send this many requests), max_in_flight, out.

# run_plan <requests per second> <steps> <seconds> <p99 limit, 0 = none> <file name> [JMeter options]
run_plan() {
    # The plugin takes only whole arrivals, so per minute is more exact than per second.
    # Its times are then in minutes too, but may have decimals.
    arrivals=$(($1 * 6000 / per_100))
    minutes=$(awk -v seconds="$3" 'BEGIN { printf "%.5f", seconds / 60 }')
    plan_steps=$2; limit=$4; name=$5
    shift 5
    # force.system.exit: after an early stop, idle threads of the plugin would keep JMeter alive
    # forever, and the capacity would never be calculated.
    /opt/jmeter/bin/jmeter -n -t "/plans/$plan" \
        -l "$out/$name.jtl" -j "$out/$name.log" \
        -Jhost="$TARGET_HOST" -Jport="$TARGET_PORT" \
        -Jmax_arrivals_per_minute="$arrivals" -Jsteps="$plan_steps" -Jramp_minutes="$minutes" \
        -Jmax_in_flight="$max_in_flight" \
        -Jtimeout_ms="$TIMEOUT_MS" -Jproducts="$SEED_PRODUCTS" \
        -Jpercent_list="$PERCENT_LIST" -Jpercent_get="$PERCENT_GET" \
        -Jpercent_name="$PERCENT_NAME" -Jpercent_write="$PERCENT_WRITE" \
        -Jmax_p99_ms="$limit" -Jmax_error_percent="$MAX_ERROR_PERCENT" \
        -Jp99_window_seconds="$P99_WINDOW_SECONDS" -Jp99_warmup_seconds=0 \
        -Jstop_file="$out/stopped.txt" -Jjmeterengine.force.system.exit=true \
        -Jmetrics_host=otel-collector -Jbackend_graphite.send_interval=5 \
        -Jhttpclient.reset_state_on_thread_group_iteration=false \
        -Jjmeter.reportgenerator.overall_granularity=5000 "$@"
}

# prometheus <query>: prints the value, or nothing if unknown
prometheus() {
    curl -fsS -m 5 -G http://prometheus:9090/api/v1/query --data-urlencode "query=$1" 2>/dev/null \
        | sed -n 's/.*"value":\[[^,]*,"\([0-9.]*\)"\].*/\1/p'
}

# Prints the highest number of busy request threads of the last 15 s, or nothing if unknown.
busy_threads() {
    prometheus 'max(max_over_time(tomcat_threads_busy_threads{job="app"}[15s]))'
}

# wait_until_idle <what is left over>
# The app also finishes requests that JMeter has given up on. Without this wait, those of the
# warm-up would slow down the measurement and be counted in it.
wait_until_idle() {
    waiting_since=$(date +%s)
    echo "Waiting until the app has finished $1 (at most $CAPACITY_DRAIN_SECONDS s)"
    # Prometheus must have seen the end of the load, not only the time before it
    sleep 15
    while busy=$(busy_threads) || true; [ "$busy" != 0 ]; do
        if [ $(($(date +%s) - waiting_since)) -ge "$CAPACITY_DRAIN_SECONDS" ]; then
            echo "WARNING: the app is still busy, or Prometheus does not answer. $1 may be mixed into what follows." >&2
            return 0
        fi
        sleep 5
    done
    echo "The app is idle after $(($(date +%s) - waiting_since)) s"
}

# dashboard_url <from> <to>, in seconds
dashboard_url() {
    echo "http://localhost:$GRAFANA_PORT/d/eshop-load-test?from=${1}000&to=${2}000"
}

# mark_phase <name> <tag> <from> <to>: shades this time in the graphs of the dashboard
mark_phase() {
    url=$(dashboard_url "$3" "$4")
    curl -fsS -m 5 -o /dev/null -H 'Content-Type: application/json' http://grafana:3000/api/annotations \
        -d "{\"time\":${3}000,\"timeEnd\":${4}000,\"tags\":[\"loadtest\",\"$2\"],\"text\":\"$1 ($test). <a href='$url'>Show only this</a>\"}" \
        || echo "WARNING: could not mark the $1 in Grafana. The links still work." >&2
}
