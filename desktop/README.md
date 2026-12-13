# Gurru Music Desktop (Rust Nativo)

Aplicación nativa de escritorio para **Gurru Music** construida en **100% Rust puro** con interfaz GPU (`eframe` / `egui`) y motor de audio nativo (`rodio` + `symphonia-all`).

## Características principales

- **Biblioteca Local & Hi-Res / FLAC**: Escaneo recursivo de carpetas de música (`FLAC`, `WAV`, `ALAC`, `AIFF`, `MP3`, `M4A`, `AAC`, `OGG`, `OPUS`), detección real de frecuencia de muestreo (`Hz`), profundidad de bits (`bit`), bitrate (`kbps`), canales, clasificación **HI-RES** (`> 48 kHz` o `> 16-bit` lossless) / **LOSSLESS**, extracción bajo demanda de carátulas embebidas, favoritos, listas locales y filtro Hi-Res.
- **Motor de audio nativo (`rodio`)**: Reproducción en hilo dedicado sin bloqueo de UI, barra de progreso interactiva (*seek*), control de volumen, aleatorio (*shuffle*), repetición (`Desactivado`, `Todo`, `Una`) y avance automático de cola.
- **YouTube Online (InnerTube)**: Búsqueda de canciones (`WEB_REMIX`), resolución de streams `audio/mp4` (`VISIONOS -> ANDROID_VR -> IOS`), caché en disco para reproducción fluida, descarga directa con **Guardar M4A**, favoritos/playlists de YouTube y **Radio infinita**.
- **Letras sincronizadas**: Integración con `LRCLIB`, soporte LRC (`[mm:ss.xx]`) y texto plano, caché local, desplazamiento automático, clic en verso para saltar y ajuste de desfase (`-0.5s / 0.0s / +0.5s`).
- **Temas independientes (Paridad Android)**: 6 estilos (`Clásico`, `AMOLED`, `Aurora`, `Vinilo` con disco giratorio GPU, `Cyberpunk`, `Bosque`) combinables libremente con 8 colores de acento (`Azul`, `Turquesa`, `Rojo`, `Naranja`, `Verde`, `Rosa`, `Violeta`, `Dorado`).
- **Cuenta Firebase & Sincronización**: Inicio de sesión, registro y recuperación de contraseña por correo con sincronización en Firestore (`users/{uid}/backups/latest`) compatible con la app Android.

## Variables de entorno opcionales (Firebase)

En compilaciones oficiales de GitHub Actions se inyectan en tiempo de compilación desde `GOOGLE_SERVICES_JSON_BASE64`:

- `GURRU_FIREBASE_API_KEY`
- `GURRU_FIREBASE_PROJECT_ID`

## Compilación (Windows / GitHub Actions)

```bash
cargo test
cargo build --release
```
