# Video Downloader

App Android (10 o superior) para descargar video o solo audio con [yt-dlp](https://github.com/yt-dlp/yt-dlp).

## Instalar

Cada cambio en `main` compila el APK y lo publica en **Releases**.
Descarga `app-arm64-v8a-debug.apk` (teléfonos antiguos de 32 bits: `armeabi-v7a`).

Cada compilación usa una firma de prueba distinta: desinstala la versión anterior antes de instalar la nueva.

## Uso

1. Pega el enlace o compártelo desde otra app.
2. Toca **Buscar formatos**.
3. Elige video o solo audio y el formato.
4. Toca **Descargar**. Los archivos quedan en `Descargas/VideoDownloader`.

Si un sitio deja de funcionar, usa **Actualizar yt-dlp**.

No descarga contenido con DRM. Descarga solo lo que tengas permiso de guardar.
