# Вариант 2: движок `mpv` / `libplacebo`

Этот каталог содержит готовый код для подключения нативного движка `libmpv` (все кодеки FFmpeg, ASS/SRT, `ewa_lanczossharp`, `FSR`, `SSimSuperRes`, `KrigBilateral`, `RAVU`, `Anime4K`, `FSRCNNX`, деинтерлейсинг `Yadif`/`Bwdif`).

Основной проект (`app/`) использует **AndroidX Media3 + 3-проходный OpenGL ES 3.0**, чтобы APK собирался гарантированно на любом ПК и в GitHub Actions без ручной загрузки тяжёлых нативных `.so` / `.aar`.

Чтобы подключить `mpv`-бэкенд:
1. Возьмите готовый `libmpv.aar` из релизов `mpv-android` (или соберите через `mpv-android/buildscripts`) и положите в `app/libs/libmpv.aar`.
2. В `app/build.gradle.kts` добавьте `implementation(files("libs/libmpv.aar"))`.
3. Скачайте официальные GLSL-шейдеры скриптом `bash scripts/download_mpv_shaders.sh` — они сохранятся в `app/src/main/assets/shaders/`.
4. Перенесите `MpvUpscaleEngine.kt`, `MpvPlayerActivity.kt` и `mpv.conf` в основной пакет `app/src/main/`.
