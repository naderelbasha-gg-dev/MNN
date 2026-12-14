#!/data/data/com.termux/files/usr/bin/bash
# Fixed report script. Takes no arguments.
echo "== space =="
df -h "$HOME" 2>/dev/null | tail -2
echo "== biggest folders in the GG folder =="
du -sh "$HOME/gg"/* 2>/dev/null | sort -h | tail -10
