[简体中文](../../../README.md) · [繁體中文](../zh-Hant/README.md) · [日本語](../ja/README.md) · [한국어](../ko/README.md) · [English](../en/README.md) · [Español](README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<p align="center">
  <img src="../../../assets/readme/hero.svg" width="100%" alt="HolyVideo — un reproductor de catálogos para Android que convierte X, Telegram, PikPak, archivos locales y plugins en un solo feed vertical">
</p>

<p align="center"><strong>Un reproductor de catálogos de Android bastante personal: convierte tus propios catálogos y fuentes de sitios en un feed vertical bien cómodo.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter">
  <img src="https://img.shields.io/badge/license-GPL--3.0-2EA44F?style=flat-square" alt="GPL-3.0">
</p>

> **Lo primero, sin rodeos**: este proyecto es solo para adultos y solo donde la ley local lo permita. El repositorio no aloja vídeos, imágenes, cómics ni novelas, ni incluye claves de API, cookies o mp4; todo sale de catálogos y fuentes que importas tú. HolyVideo no tiene relación con X, Telegram, PikPak, TikTok ni ningún sitio de contenido.

## Qué hace

HolyVideo mete tres trabajos en una sola app de Android:

- **Reproducir**: convierte tus vídeos verticales importados en un feed de uno por pantalla para deslizar arriba y abajo. Tiene velocidad, repetición, siguiente automático, doble velocidad manteniendo pulsado, reproducir al deslizar y recordar el progreso. Los vídeos horizontales se ven completos con sus barras negras, sin que nadie acabe estirado como una masa de pizza.
- **Recopilar**: la pestaña Recursos gestiona varios catálogos —actualizar, renombrar, borrar, procesar en lote, reproducir— de X, Telegram, PikPak, archivos locales Markdown / CSV / JSON, listas de suscripción, fuentes web y plugins.
- **Conectar**: **Base secreta**, en el menú superior derecho de Recursos, abre LeePark, el cliente multitodo en Flutter para manga, vídeo, novelas, audio, pequeños juegos web y plugins de sitios.

## Fuentes compatibles

- **X / Twitter**: escribe un usuario o enlace de perfil y pega tus cookies. Solo se guardan `auth_token` y `ct0`, con el inicio de sesión cifrado en el dispositivo. El catálogo guarda metadatos y enlaces directos, no vídeos; cuando caduquen esos enlaces tan efímeros, vuelve a generarlo.
- **Telegram**: TDLib oficial con tu propio `api_id`, `api_hash` y cuenta. El catálogo solo apunta canal y número de mensaje y pide los datos al reproducir; si cambias de dispositivo, toca iniciar sesión otra vez.
- **PikPak**: necesita tu cuenta y solo guarda IDs de archivo, pidiendo la dirección al reproducir. La API no es oficial: disfrútala mientras se porte bien.
- **Archivos locales**: Markdown, CSV y JSON (primero UTF-8 con BOM; si falla, GB18030). El JSON entiende `best_mp4_url`, `preview_image_url`, `variants` y compañía. Markdown / CSV no llevan mp4 dentro, así que los IDs de publicación se cruzan con los JSON importados.
- **Suscripciones / fuentes web / plugins**: pega un JSON, un código compartido, un manifiesto HTTPS o la URL de un plugin, confirma y aparece en Recursos. Instala solo fuentes en las que confíes: los scripts pueden salir a la red y leer el inicio de sesión de su propio sitio.

## Primer arranque

Una instalación nueva trae la biblioteca vacía. No es un olvido de empaquetado, es un ejercicio de rellenar huecos:

1. Abre **Recursos → menú superior derecho → Importar** y genera o importa un catálogo desde alguna fuente.
2. Vuelve a **Reproducir** y desliza; las calidades solo listan direcciones que ya estén en el catálogo.
3. Para navegar por sitios, leer manga o novelas o instalar plugins, abre **Recursos → menú superior derecho → Base secreta**.

Al actualizar solo se borra el catálogo de ejemplo si sigue tal cual; lo que hayas importado, generado, renombrado o actualizado se queda donde está.

## Base secreta: el otro inquilino del APK

La **Base secreta** de Recursos es LeePark, el cliente multitodo con plugins escrito en Flutter que vive dentro del anfitrión Compose + Miuix de HolyVideo:

<p align="center">
  <img src="../../../assets/readme/secret-base.svg" width="100%" alt="El anfitrión HolyVideo (Compose + Miuix) abre LeePark (Flutter) en su proceso :leepark independiente desde la entrada Base secreta de Recursos">
</p>

LeePark corre en su propio proceso `:leepark` para no pelearse por los decodificadores con el reproductor principal. Lleva las portadas de sitios, detalles, búsqueda, filtros, suscripciones, manga, vídeo, novelas, audio y pequeños juegos; lo que funcione depende de los scripts o plugins que instales. Su interfaz sigue el modo claro/oscuro, los colores Monet, el desenfoque y el cristal líquido del anfitrión, y la gestión de sitios incluye cosas prácticas como elegir qué plugins actualizar o restaurar de golpe los sitios integrados. Más detalles en [las notas de desarrollo de LeePark](../../../leepark/docs/DEVELOPMENT.md).

## Aspecto

El anfitrión usa Compose + Miuix: temas claro y oscuro, colores Monet en Android 12+, desenfoque de fondo y cristal líquido en Android 13+, barra inferior mini o fija e imágenes de fondo personalizadas. Cuando los fotogramas aprietan o el sistema pide quitar animaciones, baja el efecto en vez de asar el móvil por pura estética. La interfaz del anfitrión está en chino simplificado; LeePark y este conjunto de README hablan ocho idiomas (chino simplificado/tradicional, inglés, japonés, coreano, español, ruso y árabe).

## Compilar

Versión de desarrollo actual: **1.7.261** (versionCode `286`), `minSdk 26`, y por defecto solo compila `arm64-v8a`. No está en ninguna tienda ni hay un Release oficial de un clic; compílalo tú o consigue una compilación de prueba de alguien de confianza.

Requisitos: Android SDK (`compileSdk 37.2`, `targetSdk 36`) y JDK 17+; Flutter 3.50.x (Dart 3.14+) y Python 3; Rust / Cargo, Android NDK y `bash` (en Windows, Git Bash o WSL).

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # cambia esto por la ruta de tu Flutter
./gradlew :app:assembleDebug
```

El APK sale en `app/build/outputs/apk/debug/app-debug.apk`. Para una compilación de prueba sin depuración usa `./gradlew :app:assembleNodebug` (firmada con la clave debug oficial; no la subas a una tienda). Para una release de verdad, `:app:assembleRelease` y la firma corre de tu cuenta. No subas `local.properties` ni claves; aquí tampoco hay claves de API. Si la compilación no encuentra Flutter o el AAR, revisa `FLUTTER_ROOT` y `ANDROID_HOME`, y en Windows ejecuta Gradle desde Git Bash o WSL.

## Preguntas frecuentes

**¿Los vídeos se quedan girando o dicen «sin enlace directo»?**
Mira primero la red y el proxy, y luego si el enlace directo del catálogo ha caducado. Los enlaces de X duran poco: refresca el catálogo. Si es una fuente de sitio, abre Base secreta y comprueba si el plugin tiene actualización.

**¿Por qué Recursos está vacío?**
Una instalación nueva empieza vacía. Ve a **Recursos → menú superior derecho → Importar** para generar o importar un catálogo. Telegram, PikPak y X necesitan tu propia cuenta o claves.

**¿Se pueden descargar los vídeos?**
La ruta de X / Telegram / PikPak va de catálogos y metadatos y no descarga por defecto. Si un plugin de LeePark permite descargas o lectura offline, eso es otra capacidad; que funcione depende del script del sitio.

**¿Por qué hay una app Flutter dentro de mi APK?**
Porque la Base secreta es LeePark. El anfitrión lleva catálogos y reproducción; la habitación de Flutter lleva sitios y plugins. El APK engorda un poco, pero actualizar funciones de sitios no obliga a recocer todo el anfitrión.

## Descargo de responsabilidad y licencia

- Solo para adultos y solo donde la ley local lo permita. Decide tú si el contenido te conviene y si tienes derecho a verlo.
- Importa o genera solo contenido al que tengas derecho de acceso y respeta los términos de la plataforma. No es una llave mágica para saltarse muros de pago ni la ley.
- El contenido procede de sitios de terceros o de catálogos y scripts que importas. El repositorio no aloja archivos multimedia ni claves y no se responsabiliza del contenido, la disponibilidad o la seguridad de terceros.
- Sin afiliación ni asociación con X, Telegram, PikPak, TikTok ni ningún sitio de contenido; las marcas y contenidos pertenecen a sus respectivos dueños.
- Se ofrece bajo [GPLv3](../../../LICENSE), con excepciones de enlace para OpenSSL y las bibliotecas de servicios de Google Play (detalles en LICENSE). No hay garantía de que encuentres lo que te apetece ni de que algún sitio siga comportándose mañana. ¿Un fallo? Abre un [issue](https://github.com/0924lee/HolyVideo/issues) con la versión y los pasos para reproducirlo; ¿lo arreglaste tú? Manda un [PR](https://github.com/0924lee/HolyVideo/pulls).

## Agradecimientos

Gracias al proyecto https://github.com/twobirdsfly/Hentai-Park y al proyecto https://github.com/zxsos/HGhubX por su esfuerzo (parece un monstruo cosido, pero también tiene sus propias optimizaciones e innovaciones).

<p align="center">
  <img src="../../../assets/readme/thanks.svg" width="100%" alt="Diagrama de agradecimientos: HolyVideo agradece a los proyectos Hentai-Park y HGhubX por su trabajo e inspiración">
</p>

Registro de cambios: [docs/CHANGELOG.md](../../../docs/CHANGELOG.md)

Copyright (c) 2026 [0924lee](https://github.com/0924lee)
