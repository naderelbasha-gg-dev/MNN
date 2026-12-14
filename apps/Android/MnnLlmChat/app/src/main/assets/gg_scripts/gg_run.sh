#!/data/data/com.termux/files/usr/bin/bash
# GG safe runner. Fixed file that ships inside the app. The model never writes, edits or picks it.
# usage: gg_run.sh <workdir> <program> [args...]
# Any argument starting with @P@ is a path: it is resolved here and refused unless its real
# location is inside the work folder, which is how a symbolic link pointing outside is caught.
set -u

resolve() {
  if command -v realpath >/dev/null 2>&1; then
    realpath -m -- "$1" 2>/dev/null
  else
    readlink -f -- "$1" 2>/dev/null || printf '%s' ""
  fi
}

work="${1:-}"
[ -n "$work" ] || { echo "GG: no work folder"; exit 90; }
shift

[ -d "$work" ] || { echo "GG: work folder missing ($work)"; exit 91; }
real="$(resolve "$work")"
[ -n "$real" ] || { echo "GG: work folder not understood"; exit 92; }
[ "$real" = "$work" ] || { echo "GG: work folder is a symlink, refused"; exit 93; }

cd "$work" || { echo "GG: cannot enter work folder"; exit 94; }

out=()
for a in "$@"; do
  case "$a" in
    @P@*)
      rel="${a#@P@}"
      p="$(resolve "$work/$rel")"
      [ -n "$p" ] || { echo "GG: path not understood: $rel"; exit 95; }
      case "$p" in
        "$work"|"$work"/*) out+=("$p") ;;
        *) echo "GG: path outside the GG folder, refused: $rel"; exit 96 ;;
      esac
      ;;
    *) out+=("$a") ;;
  esac
done

[ "${#out[@]}" -ge 1 ] || { echo "GG: no command"; exit 97; }
exec "${out[@]}"
