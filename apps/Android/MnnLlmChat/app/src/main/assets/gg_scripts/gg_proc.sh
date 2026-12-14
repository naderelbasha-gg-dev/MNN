#!/data/data/com.termux/files/usr/bin/bash
# Fixed report script. Takes no arguments.
echo "== memory =="
free -h 2>/dev/null | head -3
echo "== biggest 10 processes =="
ps -A -o rss,pid,comm 2>/dev/null | sort -rn | head -11
