#!/usr/bin/env bash
set -euo pipefail

DEST="${1:-app/src/main/assets/shaders}"
mkdir -p "$DEST"

echo "Загрузка GLSL-шейдеров в $DEST ..."

# Anime4K (v4.x)
ANIME_BASE="https://raw.githubusercontent.com/bloc97/Anime4K/master/glsl"
curl -fsSL "$ANIME_BASE/Restore/Anime4K_Clamp_Highlights.glsl" -o "$DEST/Anime4K_Clamp_Highlights.glsl"
curl -fsSL "$ANIME_BASE/Restore/Anime4K_Restore_CNN_M.glsl" -o "$DEST/Anime4K_Restore_CNN_M.glsl"
curl -fsSL "$ANIME_BASE/Restore/Anime4K_Restore_CNN_VL.glsl" -o "$DEST/Anime4K_Restore_CNN_VL.glsl"
curl -fsSL "$ANIME_BASE/Upscale/Anime4K_Upscale_CNN_x2_M.glsl" -o "$DEST/Anime4K_Upscale_CNN_x2_M.glsl"
curl -fsSL "$ANIME_BASE/Upscale/Anime4K_Upscale_CNN_x2_VL.glsl" -o "$DEST/Anime4K_Upscale_CNN_x2_VL.glsl"
curl -fsSL "$ANIME_BASE/Upscale/Anime4K_AutoDownscalePre_x2.glsl" -o "$DEST/Anime4K_AutoDownscalePre_x2.glsl"

# FSRCNNX (igv)
curl -fsSL "https://github.com/igv/FSRCNN-TensorFlow/releases/download/1.1/FSRCNNX_x2_8-0-4-1.glsl" -o "$DEST/FSRCNNX_x2_8-0-4-1.glsl"

# KrigBilateral & SSimSuperRes (igv)
curl -fsSL "https://gist.githubusercontent.com/igv/a015fc885d5c22e6891820ad89555637/raw/KrigBilateral.glsl" -o "$DEST/KrigBilateral.glsl"
curl -fsSL "https://gist.githubusercontent.com/igv/2364ffa6e81540f29cb7ab4c9bc05b6b/raw/SSimSuperRes.glsl" -o "$DEST/SSimSuperRes.glsl"

# AMD FSR 1.0 (mpv hook port)
curl -fsSL "https://gist.githubusercontent.com/agyild/82219c545228d70c5604f865ce0b0ce5/raw/FSR.glsl" -o "$DEST/FSR.glsl"

# RAVU Lite AR r3
curl -fsSL "https://raw.githubusercontent.com/bjin/mpv-prescalers/master/ravu-lite-ar-r3.hook" -o "$DEST/ravu-lite-ar-r3.hook"

echo "Готово! Загруженные файлы:"
ls -lh "$DEST"
