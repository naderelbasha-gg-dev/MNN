#!/data/data/com.termux/files/usr/bin/bash
# Fixed report script. Takes no arguments, so nothing from a model can reach it.
echo "== local address =="
ip -4 addr show 2>/dev/null | grep -E "inet " || ifconfig 2>/dev/null | grep -E "inet "
echo "== default route =="
ip route 2>/dev/null | grep default
echo "== dns =="
getprop net.dns1 2>/dev/null
echo "== reachability =="
ping -c 2 -W 2 1.1.1.1 2>&1 | tail -3
