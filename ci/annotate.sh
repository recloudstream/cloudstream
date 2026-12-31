#!/usr/bin/env bash
# Pakai: annotate.sh <error|notice> <judul> < teks  -> tampil sebagai annotation di GitHub
msg=$(head -c 60000)
msg=${msg//'%'/'%25'}
msg=${msg//$'\r'/'%0D'}
msg=${msg//$'\n'/'%0A'}
echo "::$1 title=$2::$msg"
