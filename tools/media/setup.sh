#!/bin/sh
# Fills a fresh install on an emulator (1080 x 2340) with an invented rider, bike, trip and fuel fills.
#   SERIAL=emulator-5554 sh tools/media/setup.sh
set -e
cd "$(dirname "$0")"
p="python3 phone.py"; a="adb -s ${SERIAL:-emulator-5554}"; app=app.openraahi.debug
for x in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS RECORD_AUDIO; do $a shell pm grant $app android.permission.$x; done
$a shell am start -n $app/app.raahi.MainActivity >/dev/null; sleep 6
$p clean tap "LET'S SET" wait 1 xy 540 715 text Kabir wait 1 back tap NEXT tap SKIP wait 1 tap "Royal Enfield" tap "Himalayan 450" wait 1 \
  xy 540 1260 text Toofan wait 1 back xy 806 1503 text 8420 wait 1 back xy 540 1743 text 17 wait 1 back tap "PARK IT" wait 1 tap SKIP wait 1 tap "OPEN THE GARAGE" wait 2
$p tap TRIPS xy 403 527 text "Leh to Khardung La" wait 1 back tap PLAN wait 1 tap "RIDE THIS TRIP" tap "ADD THE USUAL" wait 1 tap BACK
$p tap GARAGE tap FUEL drag 540 1700 540 900 500
fill() {
  $p tap "<edit>" text "$1"
  $a shell "sleep 0.5; input keyevent 61; sleep 0.4; input text $2; sleep 0.4; input keyevent 61; sleep 0.4; input keyevent 123; for i in 1 2 3 4 5 6 7 8; do input keyevent 67 112; done; input text $3; sleep 0.4"
  $p back tap "LOG IT" wait 1
}
fill 14.1 1466 7760; fill 12.3 1279 8105; fill 10.6 1102 8412
