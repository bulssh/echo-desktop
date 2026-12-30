#!/usr/bin/env bash
# Fast loop without GitHub, on Linux (docs/ESSAIS-RAPIDES.md).
#   tools/dev.sh start        runs Echo from the sources; every saved file shows in it within seconds
#   tools/dev.sh shot a.png   picture of the window (waits for a running reload)
#   tools/dev.sh click X Y    click at a point of the picture
#   tools/dev.sh log          last lines of the application and of the reloads
#   tools/dev.sh stop
# ECHO_JBR: folder of a JetBrains Runtime; by default the one kept in $ECHO_DEV, or the one of Android Studio.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
dev=${ECHO_DEV:-$HOME/.echo-dev}
export DISPLAY=${ECHO_DISPLAY:-:77}
export LC_ALL=C.UTF-8
state=$root/app/build/run/main
mkdir -p "$dev"

runtime() {
    local jbr=${ECHO_JBR:-$dev/jbr}
    if [ ! -x "$jbr/bin/java" ]; then
        echo "No JetBrains Runtime in $jbr: set ECHO_JBR (Android Studio ships one, in its jbr folder)" >&2
        exit 1
    fi
    echo "$jbr/bin/java"
}

case "${1:-}" in
start)
    java=$(runtime)
    # A second Echo would only hand over to the first one.
    "$0" stop
    if ! xdotool getdisplaygeometry > /dev/null 2>&1; then
        nohup Xvfb "$DISPLAY" -screen 0 1600x1000x24 > "$dev/xvfb.log" 2>&1 &
        sleep 1
    fi
    cd "$root"
    : > "$dev/run.log"
    SKIKO_RENDER_API=SOFTWARE nohup ./gradlew :app:hotRun --auto --console=plain \
        "-Pcompose.reload.jbr.binary=$java" -Pcompose.reload.devToolsHeadless=true -Pcompose.reload.effectsEnabled=false \
        "-Pecho.devHome=$dev/data" > "$dev/run.log" 2>&1 &
    echo $! > "$dev/run.pid"
    for _ in $(seq 1 360); do
        grep -q "first frame" "$dev/run.log" && { echo "Echo is open"; exit 0; }
        kill -0 "$(cat "$dev/run.pid")" 2> /dev/null || break
        sleep 0.5
    done
    tail -n 30 "$dev/run.log" | cut -c1-300
    exit 1
    ;;
shot)
    # A change is picked up within a second; then the last build of the log must have ended.
    sleep 1
    for _ in $(seq 1 120); do
        last=$(grep -E "Change detected|BUILD (SUCCESSFUL|FAILED)" "$state"/*.chr.log | tail -n 1 || true)
        case "$last" in *"Change detected"*) sleep 0.5 ;; *) break ;; esac
    done
    sleep 1
    import -window root "${2:?picture to write}"
    case "$last" in *FAILED*) echo "The last change does not compile: tools/dev.sh log" >&2; exit 1 ;; esac
    ;;
click) xdotool mousemove "$2" "$3" click 1 ;;
log)
    tail -n 15 "$dev/run.log" | cut -c1-300
    grep -vE "Picked up" "$state"/*.chr.log | tail -n 25 | cut -c1-300
    ;;
stop)
    # Gradle leaves the application open: it is found by the argument file of this checkout.
    pkill -f "compose.reload.argfile=$state/main.argfile" || true
    for _ in $(seq 1 20); do pgrep -f "compose.reload.argfile=$state/main.argfile" > /dev/null || break; sleep 0.5; done
    ;;
*) sed -n '2,9p' "$0"; exit 2 ;;
esac
