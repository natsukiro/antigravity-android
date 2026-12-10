#!/data/data/com.agy.rt/files/usr/bin/bash
set -euo pipefail
umask 0022

PREFIX="${PREFIX:-/data/data/com.agy.rt/files/usr}"
HOME_DIR="${HOME:-/data/data/com.agy.rt/files/home}"
DPKG_BIN="$PREFIX/bin/dpkg"
DPKG_REAL="$PREFIX/bin/dpkg.real"
WRAP_PATH="$HOME_DIR/.agy_bridge/dpkg_wrap.sh"
PATCH_BIN="${AGY_PATCH_BIN:-$HOME_DIR/.agy_bridge/agy_patch}"

if [ ! -x "$DPKG_REAL" ]; then
    echo "dpkg_wrap: missing $DPKG_REAL" >&2
    exit 1
fi

dir_has_debs() {
    local d="$1"
    [ -d "$d" ] || return 1
    local first
    first=$(find "$d" \( -type f -o -type l \) -name '*.deb' -print -quit 2>/dev/null || true)
    [ -n "$first" ]
}

HAS_DEB=0
for arg in "$@"; do
    case "$arg" in
        *.deb)
            HAS_DEB=1
            break
            ;;
        *)
            if [ -d "$arg" ] && dir_has_debs "$arg"; then
                HAS_DEB=1
                break
            fi
            ;;
    esac
done

repair_wrapper_link() {
    if [ -x "$WRAP_PATH" ] && [ -e "$DPKG_BIN" ]; then
        CURRENT_LINK=$(readlink "$DPKG_BIN" 2>/dev/null || true)
        if [ "$CURRENT_LINK" != "$WRAP_PATH" ]; then
            if [ ! -L "$DPKG_BIN" ]; then
                mv -f "$DPKG_BIN" "$DPKG_REAL" 2>/dev/null || true
            fi
            ln -sf "$WRAP_PATH" "$DPKG_BIN" 2>/dev/null || true
        fi
    fi
}

if [ "$HAS_DEB" -eq 0 ]; then
    STATUS=0
    "$DPKG_REAL" "$@" || STATUS=$?
    repair_wrapper_link
    exit "$STATUS"
fi

if [ ! -x "$PATCH_BIN" ]; then
    echo "dpkg_wrap: missing or non-executable patcher: $PATCH_BIN -> $(readlink "$PATCH_BIN" 2>/dev/null || echo none)" >&2
    exit 1
fi

WORK=$(mktemp -d "${TMPDIR:-$PREFIX/tmp}/agydpkg.XXXXXX")
trap 'chmod -R u+rwX "$WORK" 2>/dev/null || true; rm -rf "$WORK"' EXIT

IDX=0
patch_deb_file() {
    local src_deb="$1"
    local out_deb="$2"
    local pkg_dir="$WORK/pkg_$IDX"
    IDX=$((IDX + 1))

    mkdir -p "$pkg_dir/DEBIAN"
    dpkg-deb --control "$src_deb" "$pkg_dir/DEBIAN"
    for cf in "$pkg_dir/DEBIAN"/*; do
        if [ -f "$cf" ]; then
            "$PATCH_BIN" --file "$cf"
        fi
    done
    dpkg-deb --fsys-tarfile "$src_deb" | "$PATCH_BIN" --tar | tar -xf - -p --delay-directory-restore -C "$pkg_dir"
    if [ -f "$pkg_dir/DEBIAN/md5sums" ] && command -v md5sum >/dev/null 2>&1; then
        (
            cd "$pkg_dir"
            LC_ALL=C find . -type f ! -path './DEBIAN/*' -print0 | LC_ALL=C sort -z | xargs -0 -r md5sum | sed 's|  \./|  |'
        ) > "$pkg_dir/DEBIAN/md5sums"
    fi
    chmod 0755 "$pkg_dir/DEBIAN"
    for ms in preinst postinst prerm postrm config; do
        if [ -f "$pkg_dir/DEBIAN/$ms" ] && [ ! -L "$pkg_dir/DEBIAN/$ms" ]; then
            chmod 0755 "$pkg_dir/DEBIAN/$ms"
        fi
    done
    dpkg-deb -Znone -b "$pkg_dir" "$out_deb" >/dev/null
    chmod -R u+rwX "$pkg_dir" 2>/dev/null || true
    rm -rf "$pkg_dir"
}

NEW_ARGS=()
DIR_IDX=0
for arg in "$@"; do
    case "$arg" in
        *.deb)
            if [ -f "$arg" ]; then
                OUT_DEB="$WORK/patched_$IDX.deb"
                patch_deb_file "$arg" "$OUT_DEB"
                NEW_ARGS+=("$OUT_DEB")
            else
                NEW_ARGS+=("$arg")
            fi
            ;;
        *)
            if [ -d "$arg" ] && dir_has_debs "$arg"; then
                OUT_DIR="$WORK/dir_$DIR_IDX"
                DIR_IDX=$((DIR_IDX + 1))
                mkdir -p "$OUT_DIR"
                while IFS= read -r -d '' rel_deb; do
                    rel_clean="${rel_deb#./}"
                    src_deb="$arg/$rel_clean"
                    if [ -f "$src_deb" ]; then
                        out_deb="$OUT_DIR/$rel_clean"
                        mkdir -p "$(dirname "$out_deb")"
                        patch_deb_file "$src_deb" "$out_deb"
                    fi
                done < <(cd "$arg" && LC_ALL=C find . \( -type f -o -type l \) -name '*.deb' -print0 | LC_ALL=C sort -z)
                NEW_ARGS+=("$OUT_DIR")
            else
                NEW_ARGS+=("$arg")
            fi
            ;;
    esac
done

STATUS=0
"$DPKG_REAL" "${NEW_ARGS[@]}" || STATUS=$?
repair_wrapper_link
exit "$STATUS"
