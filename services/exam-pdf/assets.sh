#!/bin/sh
# Downloads the pinned third-party assets of the renderer: the Typst compiler and the fonts. Every file is checked against its SHA-256, so a changed
# upstream file fails the build instead of changing the PDFs.
#
#   sh assets.sh <directory> <build-arch> <target-arch>
#
# Writes <directory>/typst-build (runs on the machine that builds), <directory>/typst-target (goes into the image) and <directory>/fonts.
# The architectures are Docker's: amd64 or arm64. To work on the service without Docker, run it with the architecture of your Linux machine twice, or
# install Typst 0.15.1 yourself and download only the fonts into a directory that you give to FONT_PATH.
set -eu

out=${1:?target directory}
build_arch=${2:?build architecture}
target_arch=${3:?target architecture}

TYPST_VERSION=0.15.1
TYPST_SHA256_AMD64=a6d077d0a95eed5a2eba715b2dae06be954f624ccbf85758a03f389ded33118c
TYPST_SHA256_ARM64=5aa8d74a3d906e60ea12a66ac2f37f8eef1b14cbad7182a745e393a10c23dcee
INTER_URL=https://github.com/rsms/inter/releases/download/v4.1/Inter-4.1.zip
INTER_SHA256=9883fdd4a49d4fb66bd8177ba6625ef9a64aa45899767dde3d36aa425756b11e
NOTO_COMMIT=1b7533d520de10deaac4179bd5c4735410868e2f
NOTO_CJK_COMMIT=f8d157532fbfaeda587e826d4cd5b21a49186f7c

fetch() { # url file sha256
	# curl waits 1, 2, 4, ... seconds between the attempts, about a minute in total.
	curl -fsSL --retry 6 -o "$2" "$1" || { echo "Download failed: $1" >&2; exit 1; }
	echo "$3  $2" | sha256sum -c - >/dev/null
}

typst() { # arch destination
	case "$1" in
	amd64) triple=x86_64-unknown-linux-musl sha=$TYPST_SHA256_AMD64 ;;
	arm64) triple=aarch64-unknown-linux-musl sha=$TYPST_SHA256_ARM64 ;;
	*) echo "unsupported architecture $1" >&2; exit 1 ;;
	esac
	fetch "https://github.com/typst/typst/releases/download/v$TYPST_VERSION/typst-$triple.tar.xz" typst.tar.xz "$sha"
	tar -xJOf typst.tar.xz "typst-$triple/typst" >"$2"
	chmod 0555 "$2"
	rm typst.tar.xz
}

mkdir -p "$out/fonts"
cd "$out"
typst "$build_arch" typst-build
typst "$target_arch" typst-target

fetch "$INTER_URL" inter.zip "$INTER_SHA256"
for style in Regular Italic SemiBold Bold BoldItalic; do
	unzip -oq -j inter.zip "extras/ttf/Inter-$style.ttf" -d fonts
done
rm inter.zip

noto="https://raw.githubusercontent.com/notofonts/notofonts.github.io/$NOTO_COMMIT/fonts"
fetch "$noto/NotoSans/hinted/ttf/NotoSans-Regular.ttf" fonts/NotoSans-Regular.ttf 478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823
fetch "$noto/NotoSans/hinted/ttf/NotoSans-Bold.ttf" fonts/NotoSans-Bold.ttf 1df075a380fc7cb898acf64c1f7b3b4dd780de3caa860178bf929de35817a913
fetch "$noto/NotoSans/hinted/ttf/NotoSans-Italic.ttf" fonts/NotoSans-Italic.ttf 467e3f89eeca4108bb8710a2b9e0cf2281ac56d5b0609211a83776d0505eecb5
fetch "$noto/NotoSans/hinted/ttf/NotoSans-BoldItalic.ttf" fonts/NotoSans-BoldItalic.ttf 1b602a9d6353be42c91df097a4857b69fa2696f26703d7a33b54a15d87c2622c
fetch "$noto/NotoSansMono/hinted/ttf/NotoSansMono-Regular.ttf" fonts/NotoSansMono-Regular.ttf db4d43374dcaf3d613296f6305c98b6c6a6a479fafa0c59fc4b5f3d3fafbf7d0
fetch "$noto/NotoSansMono/hinted/ttf/NotoSansMono-Bold.ttf" fonts/NotoSansMono-Bold.ttf 036922e0b16d008fec7ced395a26c8bc6b110cc15cdb8b7757c433ff1864959b

cjk="https://raw.githubusercontent.com/notofonts/noto-cjk/$NOTO_CJK_COMMIT/Sans/SubsetOTF/SC"
fetch "$cjk/NotoSansSC-Regular.otf" fonts/NotoSansSC-Regular.otf faa6c9df652116dde789d351359f3d7e5d2285a2b2a1f04a2d7244df706d5ea9
fetch "$cjk/NotoSansSC-Bold.otf" fonts/NotoSansSC-Bold.otf c6cb5a93abaa9edc8ee7463b7ebb7f42d618d40e6ed2f7a5371c97b0b64767c0
