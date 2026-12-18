[简体中文](../../../README.md) · [繁體中文](../zh-Hant/README.md) · [日本語](../ja/README.md) · [한국어](../ko/README.md) · [English](../en/README.md) · [Español](README.md) · [Русский](../ru/README.md) · [العربية](../ar/README.md)

<h1 align="center">HolyVideo</h1>

<p align="center">
  <img src="../../../design/icon/foreground-master.png" width="96" alt="Icono de HolyVideo">
</p>

<p align="center"><strong>Un reproductor de catálogos de Android bastante personal: Compose por fuera y un inquilino de Flutter viviendo por dentro.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/UI-Compose%20%2B%20Miuix-3482FF?style=flat-square" alt="Compose + Miuix">
  <img src="https://img.shields.io/badge/inside-LeePark%20%2F%20Flutter-46B4E7?style=flat-square&logo=flutter&logoColor=white" alt="LeePark / Flutter inside">
  <img src="https://img.shields.io/badge/license-MIT-green?style=flat-square" alt="MIT">
</p>

> **Primero, la charla seria**: este proyecto es solo para adultos y únicamente donde la ley local lo permita. Lo que importes o generes es responsabilidad tuya: asegúrate de tener derecho a verlo, de no saltarte los términos del sitio y de no tener problemas con las autoridades de tu zona. El repositorio no aloja vídeos, imágenes, cómics ni novelas, y tampoco trae claves de API, cookies ni mp4. HolyVideo no tiene relación con X, Telegram, PikPak, TikTok ni con los sitios que visita; como mucho, mantiene una enemistad cordial con sus captchas y sus enlaces caducados.

## ¿Qué es esto, en cristiano?

HolyVideo es un cliente de Android para uso personal con tres pestañas y ya: **Reproducir**, **Recursos** y **Ajustes**.

- **Reproducir**: desplázate por tus vídeos verticales, uno por pantalla, deslizando arriba y abajo. Si pones un vídeo horizontal en vertical, se encoge en el centro con barras negras, sin convertir a nadie en una tortilla plana.
- **Recursos**: el almacén de catálogos. X, Telegram, PikPak, archivos locales Markdown/CSV/JSON, suscripciones, fuentes web y plugins entran por aquí. Actualizar, renombrar, borrar, reproducir y hasta procesar varios a la vez cuando te pones productivo.
- **Ajustes**: velocidad, repetir, siguiente automático, mantener pulsado para ir al doble de velocidad, reproducir al deslizar, recordar el progreso, límite de caché, temas y un montón de interruptores para que tus dedos inquietos no se aburran.

En el menú de la esquina superior derecha de Recursos se esconde la **«Base secreta»**. Ahí dentro vive LeePark, un cliente multitodo escrito en Flutter. Cuánto manga, vídeo, novela, audio o minijuego web puedas disfrutar depende de los scripts de sitio o plugins que instales; también se encarga de gestionar sitios, búsquedas, suscripciones, traducción y filtrado. Total, que el APK es un casero de Compose que le alquila una habitación a un inquilino de Flutter, y de momento no se han tirado los platos a la cabeza.

> La versión de desarrollo actual es la **1.7.256** (versionCode `281`), `minSdk 26`, y por defecto solo compila para `arm64-v8a`. No está en ninguna tienda ni hay un Release oficial esperando con un clic. O lo compilas tú, o consigues un paquete de prueba de alguien en quien confíes. La murga detallada de versiones está en [docs/CHANGELOG.md](../../../docs/CHANGELOG.md), que habla todavía más que este archivo.

## ¿Qué hace de verdad?

| Función | Explicación para gente con prisa |
| --- | --- |
| Catálogos de X | Escribes usuarios o enlaces de perfil, pegas tus propias cookies y solo se queda con `auth_token` y `ct0`; el inicio de sesión se guarda cifrado en el dispositivo. El catálogo guarda metadatos y enlaces directos, no vídeos. Si el enlace caduca, se vuelve a generar; no vale la pena pelearse con el CDN de X. |
| Catálogos de Telegram | TDLib oficial con tu `api_id`, `api_hash` y tu cuenta. El catálogo solo apunta canal y número de mensaje, y los datos se piden al reproducir. Si cambias de dispositivo, toca volver a iniciar sesión; TDLib no reconoce caras. |
| Catálogos de PikPak | API no oficial. El catálogo guarda IDs de archivo y pide la dirección al reproducir; el inicio de sesión también queda cifrado en local. Si la API se pone de mal humor, mira si hay actualizaciones de dependencias. Es de esos recursos que se disfrutan mientras duren. |
| Importar archivos locales | Acepta Markdown, CSV y JSON. Intenta UTF-8 (con BOM incluido) y, si no puede, prueba con GB18030. El JSON entiende `best_mp4_url`, `preview_image_url`, `variants` y compañía. Markdown/CSV no llevan mp4 dentro, así que cruza los IDs de publicación con el JSON que hayas importado antes o en la misma tanda; si no coincide, te lo dice con toda la sinceridad del mundo: «sin enlace directo». |
| Suscripciones / fuentes web | Pega un JSON, código compartido, manifiesto HTTPS o dirección de plugin, confirma, y aparece en Recursos. Si la procedencia no está clara, desconfía; los scripts misteriosos no son un grupo alimenticio. |
| Reproducción | Feed vertical, un elemento por pantalla; vídeos horizontales con sus barras negras como Dios manda; repetir actual, siguiente automático, doble velocidad manteniendo pulsado, reproducir al deslizar, recordar progreso, precargar el siguiente y precalentar el reproductor de X. Por debajo va [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) 14.1.0 (Media3 / ExoPlayer). |
| Base secreta (LeePark) | Cliente multitodo con plugins: inicio del sitio, detalle, búsqueda, filtros, suscripciones, manga, vídeo, novelas, audio y juegos; lo que funcione depende de los scripts. La documentación está en [las notas de desarrollo de LeePark](../../../leepark/docs/DEVELOPMENT.md). Su interfaz sigue el modo claro/oscuro, Monet, desenfoque y cristal líquido del anfitrión, y corre en su propio proceso `:leepark` para no pelearse por los decodificadores con el reproductor principal. |
| Aspecto | El anfitrión usa Compose + Miuix 0.9.5-rc06: temas claro/oscuro, colores Monet en Android 12+, desenfoque de fondo y cristal líquido en Android 13+, barra inferior mini o fija y fondo personalizado. Si los fotogramas aprietan o el sistema pide «quitar animaciones», baja el volumen en vez de asar el móvil por pura estética. |
| Idiomas | La interfaz anfitriona está en chino simplificado. LeePark habla ocho idiomas (chino simplificado/tradicional, inglés, japonés, coreano, español, ruso y árabe), y este conjunto de README también. |

## De dónde saca el material (y el carácter de cada fuente)

- **X / Twitter**: ideal para vídeos cortos y fotos. Los enlaces directos caducan; se regeneran o se actualiza el catálogo para conseguir otros. Solo guarda la información del catálogo, no los vídeos.
- **Telegram**: necesita tus propias credenciales de API y tu inicio de sesión. El catálogo apunta canal y mensaje, y los datos se piden al reproducir. Si cambias de móvil, vuelve a iniciar sesión; no esperes que se acuerde de tu número.
- **PikPak**: necesita tu cuenta y solo guarda IDs de archivo. API no oficial; úsala mientras se porte bien.
- **Archivos locales**: van bien para catálogos exportados de otros sitios. El JSON trae enlaces directos; Markdown/CSV dependen de un JSON importado para hacer pareja.
- **Fuentes web / suscripciones / plugins**: todo viene de fuentes que importas tú. Los scripts no crecen en los árboles; no instales el primer enlace que pase. Si algo no funciona, mira si quien lo hizo ya lo ha actualizado.

La biblioteca viene vacía la primera vez. No es un fallo, es un ejercicio de rellenar huecos. Ve a **Recursos → menú superior derecho → Importar** y genera o importa un catálogo. Al actualizar solo se borra el catálogo de ejemplo si sigue tal cual; lo que hayas importado, generado, renombrado o actualizado se queda.

## Compilar este engendro

Reúne a los sospechosos habituales:

- Android Studio / Android SDK (`compileSdk 37.2`, `targetSdk 36`) y JDK 17 o superior
- Flutter 3.50.x (Dart ≥ 3.14.0) para el módulo LeePark, localizable mediante `FLUTTER_ROOT` o `PATH`
- Python 3 (el script del módulo de Flutter lo usa para pegarle un pequeño parche a WebView)
- Rust / Cargo, Android NDK y `bash`: `cms-tls` y QuickJS se compilan en local durante la build. En Windows, usa Git Bash o WSL; no te pelees con `cmd` a puñetazos
- Una red que funcione y paciencia para la primera compilación. La primera vez Gradle también fabrica el AAR de LeePark, `cms-tls` y QuickJS; con preparar un café probablemente no alcance

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export FLUTTER_ROOT="$HOME/flutter"   # cambia esto por la ruta de tu Flutter
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

El APK sale en `app/build/outputs/apk/debug/app-debug.apk`. Si quieres una compilación de prueba sin depuración, usa `./gradlew :app:assembleNodebug` (firmada con la clave debug oficial; no la subas a una tienda). Para una release de verdad, `:app:assembleRelease`, y la firma es problema tuyo. `local.properties` no entra en el repo y las claves tampoco deberían; aquí no hay claves de API, así que puedes guardar la lupa.

También puedes abrir la carpeta raíz directamente en Android Studio. Gradle trata los AAR de `:leepark` como parte de un repositorio Maven local; si se queja de que faltan, revisa `FLUTTER_ROOT` y `ANDROID_HOME`, o ejecuta una vez la línea de comandos para que se llene la caché.

## Cuando todo se va al garete

**¿El vídeo se queda girando o dice «sin enlace directo»?**
Mira primero la red y el proxy, y luego si ese enlace directo ha caducado. Los enlaces de X son efímeros; actualiza el catálogo. Si es una fuente web, entra en la Base secreta y mira si el sitio tiene actualización, o espera a que el autor del script lo arregle. Los rediseños de sitios y los scripts viejos rompen enlaces; HolyVideo no está de huelga a escondidas.

**¿Por qué Recursos está vacío?**
Una instalación nueva viene vacía; ve a **Recursos → menú superior derecho → Importar** para generar o importar un catálogo. Telegram, PikPak y X necesitan tu propia cuenta o claves; aquí no hay cuentas compartidas. El catálogo de ejemplo se borra al actualizar si nunca lo tocaste, así que no te asustes.

**¿Por qué hay un Flutter viviendo dentro del APK?**
Porque la Base secreta es LeePark. Vive en su propio proceso `:leepark`: el anfitrión lleva catálogos y reproducción, LeePark lleva sitios y plugins. Efecto secundario: el APK no es tan esbelto como una demo de Compose pura; ventaja: actualizar funciones de sitios no obliga a recocer el anfitrión entero.

**¿Se pueden descargar vídeos?**
La ruta de X / Telegram / PikPak va sobre todo de catálogos y metadatos; no acumula vídeos en el repo ni descarga por defecto. Si un plugin de LeePark admite descargas o lectura sin conexión, es otra historia: qué se puede bajar y si termina de bajarse depende del script del sitio y de tu espacio libre.

**¿Un script de sitio me pide el inicio de sesión?**
Inicia sesión en el sitio correspondiente como siempre; las cookies y sesiones se quedan en el dispositivo. No pegues en un issue registros, copias de seguridad ni capturas con cookies de tu cuenta. La app tampoco publica comentarios ni danmaku a tus espaldas: si una acción necesita tu confirmación, la pantalla pregunta primero.

**Falla la build buscando Flutter o `buildLeeParkAar` revienta**
Comprueba que `flutter --version` muestre 3.50.x, que `FLUTTER_ROOT` apunte a la raíz del SDK y que `ANDROID_HOME` apunte al SDK de Android; en Windows, llama a Gradle desde Git Bash o WSL. Si sigue de morros, borra `.gradle` y `leepark/.android` y vuelve a empezar; antes o después, o el programador o la caché tienen que ceder.

## Aviso legal

- Solo para adultos y únicamente donde la ley local lo permita. Tú decides si el contenido te corresponde y si tienes derecho a verlo.
- Importa o genera solo contenido al que tengas derecho de acceso y respeta los términos de la plataforma; esto no es una llave maestra contra muros de pago ni contra la ley.
- Todo el contenido viene de sitios de terceros o de catálogos/scripts que importas tú. El repositorio no aloja archivos multimedia ni claves y no se responsabiliza del contenido, la disponibilidad ni la seguridad de terceros.
- Sin afiliación ni colaboración con X, Telegram, PikPak, TikTok ni ningún sitio de contenido; las marcas y contenidos pertenecen a sus dueños.
- Se ofrece «tal cual» bajo MIT. No garantizamos que encuentres lo que te apetece ni que ningún sitio mañana se comporte. Si algo falla, abre un issue con la versión y los pasos para reproducirlo; por favor, no envíes cuchillos por correo.

## Registro de cambios y licencia

Registro de cambios: [docs/CHANGELOG.md](../../../docs/CHANGELOG.md), que charla más que los números de versión.

Licencia: [MIT](../../../LICENSE). Copyright (c) 2026 [0924lee](https://github.com/0924lee).

## Colofón

Empezó como un reproductor de catálogos para uso propio. Luego los catálogos se multiplicaron, los sitios se pusieron creativos, HolyVideo se quedó con la carcasa de Compose y LeePark se mudó a la habitación de Flutter; así creció hasta lo que ves. Por el camino varios asistentes de IA echaron una mano: brillantes escribir código hasta que lograban incendiar el compilador y dejarlo mirando al vacío. Si hoy funciona, gracias; si mañana se rompe, se arregla. Si encuentras un bug, trae los registros a [issues](https://github.com/0924lee/HolyVideo/issues); si ya lo arreglaste tú, mejor aún, manda un [PR](https://github.com/0924lee/HolyVideo/pulls). Y si no te apetece programar, ve a por un vaso de agua; a lo mejor cuando vuelvas ya hay una versión nueva que lo arregló.
