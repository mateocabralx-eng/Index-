# Editor IA — app Android

App Android que abre tu editor (el Space de Hugging Face) a pantalla completa.
El modelo sigue ejecutándose en la GPU del Space: un teléfono no puede correr
InstructPix2Pix con fluidez.

**Incluye:** elegir fotos de la galería, descargar resultados, "Compartir → Editor IA"
desde la galería, botón atrás, aviso sin conexión y menú para cambiar la URL.

## Opción A: compilar en GitHub (sin instalar nada)

1. Crea un repositorio nuevo en github.com y sube **todo el contenido** de esta carpeta
   (incluida la carpeta oculta `.github`). Desde la web: *Add file → Upload files*.
2. Pestaña **Actions** → si lo pide, pulsa *Enable workflows*.
3. Elige **Compilar APK → Run workflow**. Opcionalmente pega la URL de tu Space para
   que la app ya venga configurada.
4. Al terminar (unos 5 min), abre la ejecución y descarga **EditorIA-apk** en *Artifacts*.
   Es un .zip; dentro está `app-debug.apk`.
5. Pásala al teléfono, ábrela y permite "instalar apps desconocidas".

## Opción B: Android Studio

*File → Open* → esta carpeta → espera la sincronización → *Build → Build APK(s)*.
Si pide la versión de Gradle, elige la que sugiera.

## La URL del Space

- Usa la dirección **directa**: `https://usuario-nombre.hf.space`
  (también acepta `https://huggingface.co/spaces/usuario/nombre` y la convierte).
- El Space debe ser **público**; si es privado, la app no puede entrar.
- Si el Space está "dormido", la primera carga tarda un poco.

## Para publicar en Google Play

La APK de debug sirve para instalar a mano. Para Play Store necesitas una versión
*release* firmada con tu propia clave (*Build → Generate Signed Bundle / APK* en
Android Studio) y cambiar `applicationId` en `app/build.gradle` por uno tuyo.
