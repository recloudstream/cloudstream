#!/usr/bin/env bash
# Pakai: images.sh <awalan>  -> kirim bagian gambar sebagai annotation (maks 20 per step)
n=0
for f in part-"$1".*; do
    [ -f "$f" ] || continue
    if [ $n -lt 10 ]; then bash ci/annotate.sh notice "$1$n" < "$f"
    elif [ $n -lt 20 ]; then bash ci/annotate.sh warning "$1$n" < "$f"; fi
    n=$((n + 1))
done
