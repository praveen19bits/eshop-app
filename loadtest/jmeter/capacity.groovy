// Reads the raw results of a capacity test and prints how the app did in every step.
// A step passes when the p99 and the failed requests are within their limits, and the app
// answered at least 95 % of the requests that were sent in that step.
import org.apache.jmeter.save.CSVSaveService

def file = args[0]
int stepRps = args[1] as int
int steps = args[2] as int
int stepSeconds = args[3] as int
long maxP99 = args[4] as long
double maxErrors = args[5] as double

def rows = []
new File(file).withReader("UTF-8") { reader ->
    def columns = CSVSaveService.csvReadFile(reader, ',' as char) as List
    int startAt = columns.indexOf("timeStamp")
    int tookAt = columns.indexOf("elapsed")
    int okAt = columns.indexOf("success")
    String[] row
    while ((row = CSVSaveService.csvReadFile(reader, ',' as char)).length > okAt) {
        rows << [start: row[startAt] as long, took: row[tookAt] as long, ok: row[okAt] == "true"]
    }
}
if (!rows) {
    println "Capacity: unknown, no request was sent. Look at results.log."
    return
}

long first = rows.min { it.start }.start
long last = rows.max { it.start }.start
def stepOf = { long time -> (time - first).intdiv(stepSeconds * 1000L) as int }
def sent = rows.groupBy { stepOf(it.start) }
def answered = rows.findAll { it.ok }.countBy { stepOf(it.start + it.took) }
def oneDecimal = { double value -> String.format(Locale.ROOT, "%.1f", value) }

// The times must be sorted
def percentileOf = { List times, double share -> times[(int) Math.ceil(times.size() * share) - 1] }

def format = "%9s %9s %9s %11s %7s %7s %7s %9s  %s"
println String.format(format, "target/s", "requests", "sent/s", "answered/s", "p50 ms", "p95 ms", "p99 ms", "failed %", "result")
int capacity = 0
boolean ended = false
boolean jmeterLimit = false
for (int step = 0; step < steps && sent[step] && !ended; step++) {
    int target = (step + 1) * stepRps
    def times = sent[step]*.took.sort()
    def percentile = { double share -> percentileOf(times, share) }
    // The step in which the test was stopped is shorter
    double seconds = Math.min(stepSeconds as double, (last - first) / 1000.0d - step * stepSeconds)
    boolean complete = seconds > stepSeconds - 2
    seconds = complete ? stepSeconds : Math.max(seconds, 1.0d)
    double sentRate = times.size() / seconds
    double answeredRate = (answered[step] ?: 0) / seconds
    double errors = 100.0d * sent[step].count { !it.ok } / times.size()

    def reasons = []
    if (percentile(0.99d) > maxP99) reasons << "p99 too high"
    if (errors > maxErrors) reasons << "too many failures"
    if (answeredRate < 0.95d * sentRate) reasons << "cannot keep up"
    if (!reasons && !complete) reasons << "stopped before the end"
    // The app was fine, but the load was not there: the step proves nothing
    if (!reasons && sentRate < 0.85d * target) {
        reasons << "JMeter sent too little"
        jmeterLimit = true
    }
    ended = !reasons.isEmpty()
    if (!ended) capacity = target
    println String.format(format, target, times.size(), oneDecimal(sentRate), oneDecimal(answeredRate), percentile(0.5d),
        percentile(0.95d), percentile(0.99d), oneDecimal(errors), ended ? "FAILED: " + reasons.join(", ") : "ok")
}
println()
def allTimes = rows*.took.sort()
println "Whole test: ${rows.size()} requests sent to the app, p50 ${percentileOf(allTimes, 0.5d)} ms, " +
    "p95 ${percentileOf(allTimes, 0.95d)} ms, p99 ${percentileOf(allTimes, 0.99d)} ms, " +
    "${oneDecimal(100.0d * rows.count { !it.ok } / rows.size())} % failed"
if (jmeterLimit) {
    println "Capacity: at least $capacity requests/s. JMeter could not send more, see README.md."
} else if (!ended) {
    println "Capacity: at least $capacity requests/s. The limit was not reached, raise CAPACITY_MAX_RPS."
} else if (capacity == 0) {
    println "Capacity: below $stepRps requests/s. Lower CAPACITY_STEP_RPS to measure it."
} else {
    println "Capacity: about $capacity requests/s. ${capacity + stepRps} requests/s was too much."
}
