#!/usr/bin/env bash
# Uji di emulator memakai APK "smooth" (tidak debuggable), seperti yang dipasang pengguna:
# putar video, Smooth Motion nyala/mati, Stats for Nerds, keluar-masuk, lalu layar-layar
# baru (tab bar melayang, pengaturan pemutar, Liquid Glass). Gagal kalau crash.
PKG=com.lagradost.cloudstream3.debug
PLAYER=com.lagradost.cloudstream3.ui.player.DownloadedPlayerActivity

adb root && adb wait-for-device
adb install -r apk/*.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell settings put secure immersive_mode_confirmations confirmed
adb push ci/test.mkv /data/local/tmp/test.mkv
uid=$(adb shell stat -c %u /data/data/$PKG | tr -d '\r')
context=$(adb shell ls -dZ /data/data/$PKG | awk '{print $1}' | tr -d '\r')
adb shell "mkdir -p /data/data/$PKG/files && cp /data/local/tmp/test.mkv /data/data/$PKG/files/ \
    && chown -R $uid:$uid /data/data/$PKG/files && chcon -R $context /data/data/$PKG/files"
adb logcat -c

play() {
    adb shell am start -W -n $PKG/$PLAYER -a android.intent.action.VIEW \
        -d file:///data/data/$PKG/files/test.mkv -t video/x-matroska
}
dump() {
    rm -f ui.xml
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml > ui.xml
}
missing() {
    echo "tidak ketemu: $1" >> problems.txt
    grep -oE '(text|content-desc)="[^"]+"' ui.xml | head -25 >> problems.txt
}
# Jeda video (uiautomator butuh layar diam), tampilkan kontrol, lalu ketuk / tahan tombol.
control() {
    adb shell input keyevent KEYCODE_MEDIA_PAUSE
    sleep 4
    for attempt in 1 2 3; do
        dump
        xy=$(python3 ci/find.py "$2" ui.xml)
        if [ -n "$xy" ]; then
            if [ "$1" = hold ]; then adb shell input swipe $xy $xy 900; else adb shell input tap $xy; fi
            sleep 3
            return 0
        fi
        adb shell input tap 960 250   # tampilkan / sembunyikan kontrol
        sleep 3
    done
    missing "$2"
}
# Ketuk elemen di layar biasa (bukan pemutar).
press() {
    for attempt in 1 2 3; do
        dump
        xy=$(python3 ci/find.py "$1" ui.xml)
        if [ -n "$xy" ]; then
            adb shell input tap $xy
            sleep 4
            return 0
        fi
        adb shell input swipe 540 1500 540 800 300
        sleep 3
    done
    missing "$1"
}
resume() { adb shell input keyevent KEYCODE_MEDIA_PLAY; sleep "$1"; }
shot() { adb exec-out screencap -p > "shot-$1.png"; }
mark() { adb shell log -t SmoothTest "$1"; }
memory() { adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|TOTAL:|Graphics:" | head -3; }

play
sleep 25
mark "1 biasa"; shot p1
control tap "Smooth Motion"
resume 14; mark "2 smooth aktif"; shot p2
control hold "Smooth Motion"          # Stats for Nerds
resume 10; mark "3 stats"; shot p3
{ echo "memori saat memutar:"; memory
  adb shell top -b -n 1 | grep -E "cloudstream|%cpu" | head -4; } > numbers.txt
control tap "Smooth Motion"           # matikan
resume 8; mark "4 smooth mati"; shot p4
control tap "Smooth Motion"           # nyalakan lagi
adb shell input keyevent KEYCODE_HOME; sleep 4
play; sleep 4
resume 12; mark "5 kembali dari home"; shot p5
adb shell am force-stop $PKG
play; sleep 30; mark "6 buka ulang"; shot p6

# ---- layar aplikasi ----
adb shell am force-stop $PKG
activity=$(adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $PKG | tail -1 | tr -d '\r')
{ echo "buka aplikasi (dingin):"; adb shell am start -W -n "$activity" | grep -E "TotalTime|Status"; } >> numbers.txt
sleep 10
for step in 1 2 3 4 5 6 7 8; do
    dump
    grep -q "id/navigation_settings" ui.xml && break
    for word in "Skip setup" "Next" "Done" "OK"; do
        xy=$(python3 ci/find.py "$word" ui.xml)
        [ -n "$xy" ] && break
    done
    [ -n "$xy" ] && adb shell input tap $xy
    sleep 5
done
sleep 5; shot u1
press "Settings"; shot u2
press "Player"; shot u3
adb shell input keyevent KEYCODE_BACK; sleep 3
press "Layout"; press "Liquid Glass"; shot u4
adb shell input swipe 540 1600 540 500 400; sleep 3; shot u5
adb shell input keyevent KEYCODE_BACK; sleep 3
press "Floating Tab Bar"; shot u6
adb shell input keyevent KEYCODE_BACK; sleep 3
{ echo "memori di pengaturan:"; memory; } >> numbers.txt

adb logcat -d > logcat.txt
alive=$(adb shell pidof $PKG)

# Gambar dikirim lewat annotation (dipecah), jadi ukurannya dibatasi.
pack() { # $1 = awalan nama bagian, sisanya = argumen montage
    name=$1; shift
    for quality in 50 42 35 28 22 16; do
        montage "$@" -quality $quality $name.jpg
        [ "$(stat -c %s $name.jpg)" -le 54000 ] && break
    done
    base64 -w0 $name.jpg | split -b 3700 -d -a 2 - part-$name.
}
pack img -geometry 480x+3+3 -tile 2x shot-p[1-6].png
pack ui -geometry 340x+3+3 -tile 3x shot-u[1-6].png

bash ci/annotate.sh notice angka < numbers.txt
# satu annotation dibatasi sekitar 4 KB
grep -E "SmoothTest|SmoothMotion|SmoothCore" logcat.txt | cut -c32-200 \
    | uniq -c -f4 | tail -45 | bash ci/annotate.sh notice log
grep -E "AndroidRuntime|Fatal signal|FATAL|DEBUG   :|ExoPlayerImplInternal|MediaCodecVideoRenderer" logcat.txt \
    | cut -c32-220 | head -c 3500 | bash ci/annotate.sh notice crash-log
[ -f problems.txt ] && bash ci/annotate.sh error tombol < problems.txt

if grep -qE "FATAL EXCEPTION|Fatal signal" logcat.txt || [ -z "$alive" ]; then
    echo "aplikasi crash" | bash ci/annotate.sh error uji
    exit 1
fi
if ! grep -qE "SmoothMotion.*stats source=(1[5-9]|2[0-9])" logcat.txt; then
    echo "Smooth Motion tidak menerima frame dengan lancar (sumber 24 fps)" | bash ci/annotate.sh error uji
    exit 1
fi
