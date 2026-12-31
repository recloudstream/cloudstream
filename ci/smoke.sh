#!/usr/bin/env bash
# Uji di emulator: putar video contoh di pemutar CloudStream, nyalakan dan matikan
# Smooth Motion, keluar lalu masuk lagi, dan pastikan tidak crash.
PKG=com.lagradost.cloudstream3.debug
PLAYER=com.lagradost.cloudstream3.ui.player.DownloadedPlayerActivity

adb install -r apk/*.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell settings put secure immersive_mode_confirmations confirmed
adb push ci/test.mkv /data/local/tmp/test.mkv
adb shell "cat /data/local/tmp/test.mkv | run-as $PKG sh -c 'mkdir -p files && cat > files/test.mkv'"
adb logcat -c

play() {
    adb shell am start -W -n $PKG/$PLAYER -a android.intent.action.VIEW \
        -d file:///data/data/$PKG/files/test.mkv -t video/x-matroska
}
dump() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml > ui.xml
}
# Jeda video (uiautomator butuh layar diam), tampilkan kontrol, lalu ketuk tombol.
tap() {
    adb shell input keyevent KEYCODE_MEDIA_PAUSE
    sleep 4
    for attempt in 1 2 3; do
        dump
        xy=$(python3 ci/find.py "$1" ui.xml)
        if [ -n "$xy" ]; then
            adb shell input tap $xy
            sleep 3
            return 0
        fi
        adb shell input tap 960 250   # tampilkan / sembunyikan kontrol
        sleep 3
    done
    echo "tidak ketemu: $1" >> problems.txt
    grep -oE 'text="[^"]+"' ui.xml | head -30 >> problems.txt
    return 1
}
resume() { adb shell input keyevent KEYCODE_MEDIA_PLAY; sleep "$1"; }
shot() { adb exec-out screencap -p > "shot-$1.png"; }
mark() { adb shell log -t SmoothTest "$1"; }

play
sleep 25
mark "1 biasa"; shot 1
tap "Smooth Motion"; shot 2          # kontrol glass, saat dijeda
resume 14; mark "2 smooth aktif"; shot 3
tap "Smooth Motion"                   # matikan
resume 8; mark "3 smooth mati"; shot 4
tap "Smooth Motion"                   # nyalakan lagi
adb shell input keyevent KEYCODE_HOME; sleep 4
play; sleep 4
resume 12; mark "4 kembali dari home"; shot 5
adb shell am force-stop $PKG
play; sleep 30; mark "5 buka ulang dengan smooth aktif"; shot 6

adb logcat -d > logcat.txt
alive=$(adb shell pidof $PKG)

montage -geometry 480x+4+4 -tile 2x shot-[1-6].png -quality 38 all.jpg
base64 -w0 all.jpg | split -b 3800 - part.
n=0
for f in part.*; do
    if [ $n -lt 10 ]; then bash ci/annotate.sh notice "img$n" < "$f"
    elif [ $n -lt 20 ]; then bash ci/annotate.sh warning "img$n" < "$f"; fi
    n=$((n + 1))
done

# satu annotation dibatasi sekitar 4 KB
grep -E "SmoothTest|SmoothMotion|SmoothCore" logcat.txt | cut -c32-200 \
    | uniq -c -f4 | tail -45 | bash ci/annotate.sh error log
grep -E "AndroidRuntime|Fatal signal|FATAL|DEBUG   :|ExoPlayerImplInternal|MediaCodecVideoRenderer" logcat.txt \
    | cut -c32-220 | head -c 3500 | bash ci/annotate.sh error crash-log
[ -f problems.txt ] && bash ci/annotate.sh error tombol < problems.txt

if grep -qE "FATAL EXCEPTION|Fatal signal" logcat.txt || [ -z "$alive" ]; then
    echo "aplikasi crash" | bash ci/annotate.sh error uji
    exit 1
fi
if ! grep -qE "SmoothMotion.*stats source=[1-9]" logcat.txt; then
    echo "Smooth Motion tidak pernah menerima frame" | bash ci/annotate.sh error uji
    exit 1
fi
