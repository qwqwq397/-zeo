#!/bin/zsh
set -eu -o pipefail
cd "${0:A:h}"
ff=${FFMPEG:-ffmpeg}
art=${ART:-"$PWD/../android/app/src/main/res"}
sourceVideo=${SOURCE:-"$PWD/../交付/梅间实录.mp4"}
mkdir -p output
if [[ ! -x ./output/print || -n "$(find . -maxdepth 1 -name '*.swift' -newer ./output/print -print)" ]]; then
    swiftc -module-cache-path output/modules -target arm64-apple-macosx12.0 -swift-version 5 -O -whole-module-optimization *.swift -o output/print
fi

overlay="[0:v]scale=1920:1080:out_color_matrix=bt709:out_range=tv,format=yuv420p[paper];[1:v]fps=30:start_time=0,scale=450:1000:flags=lanczos+accurate_rnd+full_chroma_int,setsar=1[phone];[paper][phone]overlay=x=1214:y=40:eof_action=repeat:format=yuv420[out]"
readframe=(-loglevel error -nostdin -f rawvideo -pixel_format bgra -video_size 1920x1080 -framerate 30 -i -)
if [[ -n ${1:-} ]]; then
    for t in "$@"; do
        ./output/print "$art" $t | "$ff" "${readframe[@]}" -ss "$t" -i "$sourceVideo" -filter_complex "$overlay" -map '[out]' -frames:v 1 -an -y "output/preview_$t.png"
    done
else
    ./output/print "$art" | "$ff" "${readframe[@]}" -i "$sourceVideo" -filter_complex "$overlay" -map '[out]' -an -sn -dn -frames:v 2968 -c:v libx264 -threads 4 -preset fast -crf 15 -maxrate 16M -bufsize 32M -g 60 -color_range tv -colorspace bt709 -color_primaries bt709 -color_trc bt709 -pix_fmt yuv420p -map_metadata -1 -metadata title="我爱你 · 梅间" -movflags +faststart -y output/roadshow.mp4
fi
