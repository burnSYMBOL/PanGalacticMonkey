#!/bin/bash
# Used by arm32-test.yml: arm32-test.sh tv|phone. Pictures and logs go to out/.
on=$1; H=com.burnsymbol.pangalacticmonkey.hefty; C=com.burnsymbol.pangalacticmonkey.chunky; [ "$on" = phone ] && C=$C.mobile; bad=0
A="$ANDROID_HOME/platform-tools/adb"
sh_(){ timeout 60 "$A" shell "$@" </dev/null; }
key(){ sh_ input keyevent "$@"; }
hold(){ sh_ "input keyevent --longpress $1"; }
shot(){ timeout 30 "$A" exec-out screencap -p </dev/null > "out/$1.png"; }
say(){ echo "$*" | tee -a out/log.txt; }
hit(){ sh_ uiautomator dump /sdcard/u.xml >/dev/null 2>&1; b=$(sh_ cat /sdcard/u.xml | tr '>' '\n' | grep -E "(text|content-desc)=\"$1" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr ',\n' '  '); [ -n "$b" ] || { say "no button: $1"; return 1; }; set -- $b; sh_ input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 3; }
open(){ sh_ "am start -W -n $1 -a android.intent.action.VIEW -d '$2'" > /dev/null; }
alive(){ if sh_ pidof "$1" >/dev/null; then say "  running after: $2"; else say "  STOPPED after: $2"; bad=1; fi; }

cfg=$ANDROID_AVD_HOME/t.avd/config.ini
[ "$on" = tv ] && sed -i '/hw.lcd/d' $cfg && printf 'hw.lcd.width=1920\nhw.lcd.height=1080\nhw.lcd.density=320\n' >> $cfg
[ "$on" = phone ] && sed -i '/hw.lcd/d' $cfg && printf 'hw.lcd.width=1080\nhw.lcd.height=2280\nhw.lcd.density=420\n' >> $cfg
# The TV only listens to a key it was given at the start
[ -f ~/.android/adbkey ] || "$A" keygen ~/.android/adbkey
"$A" start-server
"$ANDROID_HOME/emulator/emulator" -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 -cores 4 > out/emulator.txt 2>&1 &
for i in $(seq 1 120); do [ "$(timeout 5 "$A" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && up=1 && break; sleep 2; done
[ "$up" = 1 ] || { say 'Android did not start'; tail -5 out/emulator.txt; exit 1; }
sleep 15
say "Android $(sh_ getprop ro.build.version.release), $(sh_ getprop ro.build.characteristics), runs: $(sh_ getprop ro.product.cpu.abilist)"
"$A" logcat -G 8M; "$A" logcat -c

B=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
h=apk/hefty-copy.apk; python3 .github/arm32-test-copy.py apk/ARM32-Hefty*.apk apk/h.apk && "$B/zipalign" -P 16 -f 4 apk/h.apk $h &&
  keytool -genkeypair -keystore k -storepass android -alias k -keyalg RSA -validity 9 -dname CN=test 2>/dev/null && "$B/apksigner" sign --ks k --ks-pass pass:android $h && say 'Hefty: a copy the emulator can translate, see arm32-test-copy.py' || h=$(ls apk/ARM32-Hefty*.apk)
chunky=ARM32; [ "$on" = phone ] && chunky=Mobile-ARM32
for f in apk/$chunky-Chunky*.apk $h; do say "$(basename "$f"): $(timeout 300 "$A" install "$f" 2>&1 | tail -1)"; done
for p in $H $C; do say "$p runs as $(sh_ dumpsys package $p | grep -o 'primaryCpuAbi=.*')"; done

video=https://upload.wikimedia.org/wikipedia/commons/transcoded/c/c0/Big_Buck_Bunny_4K.webm/Big_Buck_Bunny_4K.webm.480p.vp9.webm
say CHUNKY; m=$C/com.example.tvbrowser.MainActivity
open $m https://en.wikipedia.org/wiki/Gold; sleep 35; shot chunky-1-page; alive $C "a page"
for i in 1 2 3 4 5 6 7 8; do key 20; done; key 22 22; sleep 2; shot chunky-2-remote
key 82; sleep 4; shot chunky-3-menu; key 4; sleep 1
open $m 'https://m.youtube.com/watch?v=aqz-KE-bpKQ'; sleep 40; shot chunky-4-youtube; alive $C "YouTube"
open $m $video; sleep 5; hit "Open in the browser"; sleep 20; shot chunky-6-video; sleep 15; shot chunky-7-video-later; alive $C "a video"
sh_ am force-stop $C

# Chromium limits each page to a list of ARM system calls. The emulator makes Intel ones, so Android would stop the page.
sh_ "echo '_ --no-sandbox' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; settings put global debug_app $H"
say HEFTY; m=$H/com.google.android.apps.chrome.Main
sh_ am start -W -n $m | grep Status | tee -a out/log.txt; sleep 25; shot hefty-1-first; hit "Quick start"; shot hefty-2-ready; hit "Start"; alive $H "the first start"
open $m https://en.wikipedia.org/wiki/Gold; sleep 60; shot hefty-3-page; alive $H "a page"
key 20; sleep 1; key 20; sleep 1; hold 23; sleep 2; shot hefty-4-pointer
for i in $(seq 1 30); do key 20; done; sleep 1; shot hefty-5-scrolled
open $m 'https://m.youtube.com/watch?v=aqz-KE-bpKQ'; sleep 40; shot hefty-6-youtube; alive $H "YouTube"
open $m 'https://chromewebstore.google.com/detail/dark-reader/eimadpbcbfnmbkopoojfekhnkhdbieeh?hl=en'; sleep 20; shot hefty-8-store; alive $H "the Chrome Web Store"
# The page itself can't be read from outside, so these are positions. "Don't use Chrome" first, where the store asks
sleep 50; shot hefty-8a-loaded
if [ "$on" = tv ]; then sh_ input tap 1416 494; sleep 4; sh_ input tap 1740 562; else sh_ input tap 540 2016; fi
sleep 15; shot hefty-8b-add; hit "I understand the risk, add"; sleep 40; shot hefty-8c-added
open $m https://en.wikipedia.org/wiki/Iron; sleep 40; shot hefty-8d-dark-reader; alive $H "adding Dark Reader"
open $m $video; sleep 20; if [ "$on" = tv ]; then sh_ input tap 960 436; else sh_ input tap 540 1056; fi; sleep 25; shot hefty-9-video; sleep 10; shot hefty-9-video-later; alive $H "a video"

timeout 60 "$A" logcat -d > out/logcat.txt; timeout 60 "$A" logcat -b crash -d > out/crashes.txt
n=$(grep -cE "(Process: |>>> ).*pangalacticmonkey" out/crashes.txt); say "Crashes of ours: $n"; [ "$n" = 0 ] || bad=1
{ echo '```'; cat out/log.txt; echo '```'; } >> "$GITHUB_STEP_SUMMARY"
"$A" emu kill >/dev/null 2>&1
exit $bad
