# PocoCam

App de cámara ligera para el **POCO X6 Pro** (Kotlin + CameraX + Camera2 interop).

## Qué hace
- Foto en máxima calidad JPEG (100 %) con reducción de ruido, nitidez, tonemap y estabilización óptica en modo "alta calidad".
- Resolución: ~16 MP (binning del sensor de 64 MP, mejor en poca luz) o MAX (la mayor que exponga el teléfono). El botón muestra la resolución real.
- Modos HDR / Noche / Auto IA del fabricante, **solo si el teléfono los expone** a apps de terceros.
- Toque para enfocar, pellizco para zoom, compensación de exposición, flash, 0.6x / 1x / 2x según lo que exponga el sistema.
- Rendimiento: solo 2 casos de uso (vista previa + foto), vista previa por SurfaceView, R8 activado.
- Guarda en `Pictures/PocoCam`.

## Compilar con GitHub Actions
1. Crea un repositorio y sube todo el contenido de esta carpeta.
2. Ve a **Actions → Build APK** (se ejecuta solo al hacer push). Descarga `PocoCam.apk` en *Artifacts*.
3. Para publicar: `git tag v1.0.0 && git push --tags` y el APK aparece en **Releases**.

## Compilar en local
Android Studio (Hedgehog o superior) → abrir carpeta → Run. O `gradle :app:assembleRelease` con JDK 17.

## Limitaciones
- La calidad final depende del ISP de Xiaomi: sin extensiones, el resultado es parecido a la cámara estándar con mejores parámetros. No iguala el HDR+ de GCam.
- El APK release va firmado con la clave debug (instalable directo). Para Play Store crea tu propio keystore.

## Siguientes pasos
Captura RAW/DNG, apilado multi-frame con alineación (modo noche propio), modo Pro (ISO / velocidad), lente ultra gran angular por ID físico.
