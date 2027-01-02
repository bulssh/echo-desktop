#!/bin/bash
# Makes four-minute songs in the formats of the services, for the test ListeningOnPhoneTest. usage: tools/android-songs.sh <folder>
set -eu
mkdir -p "$1"
make() { # name, samples per second, then the options of the encoder
  local name=$1 rate=$2; shift 2
  ffmpeg -loglevel error -y -f lavfi -i "aevalsrc='0.3*sin(2*PI*t*(220+20*sin(t)))+0.1*random(0)|0.3*sin(2*PI*t*(330+20*sin(t)))+0.1*random(1)':s=$rate:d=240" "$@" "$OUT/$name" </dev/null
}
OUT=$1
make flac16-44.flac 44100 -sample_fmt s16
make flac16-48.flac 48000 -sample_fmt s16
make flac24-44.flac 44100 -sample_fmt s32 -bits_per_raw_sample 24
make flac24-96.flac 96000 -sample_fmt s32 -bits_per_raw_sample 24
make mp3-320.mp3 44100 -b:a 320k
make opus.webm 48000 -b:a 160k
make aac.m4a 44100 -b:a 192k
ls -l "$OUT"
