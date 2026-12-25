#!/data/data/com.termux/files/usr/bin/bash
# A7z-next for Termux: installer
#
# Copyright (C) 2026 richardyusan - https://github.com/richardyusan/a7z-next
# SPDX-License-Identifier: LGPL-2.1-or-later
#
#   curl -fsSL https://raw.githubusercontent.com/richardyusan/a7z-next/main/termux/install.sh | bash
#   A7Z_REF=branch ...   installs another branch or tag
#   bash install.sh --uninstall
set -e

REPO=https://github.com/richardyusan/a7z-next
REF=${A7Z_REF:-main}
FILES="a7z.py a7z_gui.py a7z_lang.py a7z_ops.py icons"

case "${PREFIX:-}" in
    *com.termux*) ;;
    *) echo "This installer works only in Termux." >&2; exit 1 ;;
esac
DIR=$PREFIX/share/a7z-next
CMD=$PREFIX/bin/a7z
WIDGET=$HOME/.shortcuts/A7z-next

if [ "${1:-}" = --uninstall ]; then
    rm -rf "$DIR"
    rm -f "$CMD" "$WIDGET"
    echo "A7z-next was removed. Settings are in ~/.config/a7z-next"
    exit 0
fi

need=
command -v python >/dev/null || need="$need python"
command -v 7zz >/dev/null || command -v 7z >/dev/null || need="$need 7zip"
command -v termux-am >/dev/null || need="$need termux-am"
if [ -n "$need" ]; then
    echo "Installing packages:$need"
    # shellcheck disable=SC2086
    pkg install -y $need </dev/null
fi

src=$(cd "$(dirname "${BASH_SOURCE[0]:-.}")" 2>/dev/null && pwd || true)
temp=
trap '[ -z "$temp" ] || rm -rf "$temp"' EXIT
if [ ! -f "$src/a7z.py" ] || [ ! -f "$src/a7z_ops.py" ]; then
    echo "Downloading A7z-next ($REF)..."
    temp=$(mktemp -d)
    curl -fsSL "$REPO/archive/$REF.tar.gz" | tar -xz -C "$temp" --strip-components=1
    src=$temp/termux
fi

rm -rf "$DIR.new"
mkdir -p "$DIR.new"
for f in $FILES; do cp -r "$src/$f" "$DIR.new/"; done
rm -rf "$DIR"
mv "$DIR.new" "$DIR"

cat > "$CMD" <<EOF
#!$PREFIX/bin/sh
exec python "$DIR/a7z.py" "\$@"
EOF
chmod 700 "$CMD"
# button for the app Termux:Widget
mkdir -p "$HOME/.shortcuts"
printf '#!%s/bin/sh\nexec a7z\n' "$PREFIX" > "$WIDGET"
chmod 700 "$WIDGET"

if [ ! -d "$HOME/storage" ]; then
    echo "Allow access to files in the dialog of Android."
    termux-setup-storage </dev/null || true
fi

echo
echo "A7z-next is ready. Start it with the command:  a7z"
echo "It needs the app Termux:GUI from the same source as Termux (F-Droid or GitHub):"
echo "  https://f-droid.org/packages/com.termux.gui/"
echo "  https://github.com/termux/termux-gui/releases"
