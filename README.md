# ⛏ Xenworld — Android con Google Filament

Juego voxel estilo Minecraft para Android, renderizado con **Filament** (motor de
Google: PBR, Vulkan/OpenGL, el mismo que usan apps como el visor de glTF de Google).

**No necesitas PC ni Android Studio:** escribes con GitSync en tu móvil, GitHub
compila la APK en la nube con GitHub Actions, y la descargas lista para instalar.

```
Tu móvil (GitSync) ──push──▶ GitHub (repo Xenworld)
                                  │
                    GitHub Actions compila (ubuntu + SDK Android + Gradle)
                                  │
                    APK gratis en Actions → Artifacts → tu móvil 📱
```

## ✅ Lo que ya incluye esta primera versión (v1)

- Mundo voxel procedural 48×48×32: colinas, montañas con nieve, playa, agua y árboles.
- Primera persona con física (gravedad, salto, colisiones, nado) y modo **volar**.
- Romper y poner bloques desde la mira; hotbar con 10 bloques (césped, tierra,
  piedra, adoquín, tablas, tronco, hojas, arena, vidrio, ladrillo).
- Controles táctiles: joystick izquierdo, arrastrar para mirar, botones
  ⬆ saltar / ⛏ romper (mantener) / 🧱 poner. Teclado WASD si conectas uno.
- Ciclo día/noche con un toque (☀/🌙), luz solar con sombras y cielo.
- **Guardado automático** del mundo en el móvil (`world.bin`): al volver a abrir, sigues donde ibas.
- Botón 🌍 Nuevo genera otro mundo con semilla aleatoria.
- Material Filament "lit" compilado en tiempo de ejecución (sin `matc`).
- Workflow de GitHub Actions: compila sola en cada push; al empujar un tag `v*`
  crea una **Release** con la APK adjunta.

## 📱 Método GitSync → GitHub → APK (paso a paso)

### 1) Crear un token de GitHub (una sola vez)

GitSync no usa tu contraseña de GitHub: usa un *Personal Access Token*.

1. En el navegador del móvil entra en **github.com → Settings → Developer settings →
   Personal access tokens → Fine-grained tokens → Generate new token**.
2. Nombre: `gitsync-xenworld`. Expiración: 90 días (o sin caducidad).
3. **Repository access:** *Only select repositories* → `Xenworld`.
4. **Permissions → Repository permissions:** `Contents` = **Read and write**.
   (`Metadata` queda en lectura, viene solo.) Generar y **copiar el token**.

### 2) Enlazar GitSync con tu cuenta

1. Abre **GitSync → ⚙ Ajustes → Cuentas / GitHub** (el nombre exacto varía por versión).
2. Usuario: `tomatesyverduras`. Contraseña: **pega el token** (no tu clave de GitHub).

### 3) Clonar el repo vacío en el móvil

1. En GitSync: **+ / Añadir repositorio → Clonar**.
2. URL remota: `https://github.com/tomatesyverduras/Xenworld.git`
3. Carpeta local: `Xenworld` (p. ej. `Internal storage/Xenworld`).
   Como el repo está vacío, GitSync puede avisar de "empty repository": es normal, acepta.

### 4) Meter el código del proyecto en esa carpeta

1. Descarga el **ZIP del proyecto** (`Xenworld-android.zip`, adjunto en el chat de Perchance).
2. Descomprímelo con tu explorador de archivos **dentro** de la carpeta `Xenworld` del paso 3.
3. Comprueba que la estructura queda así (⚠️ **sin carpeta anidada** `Xenworld/Xenworld`):

```
Xenworld/
├── .github/workflows/build-apk.yml   ← ¡clave! esto activa la compilación
├── .gitignore
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── app/
│   ├── build.gradle.kts
│   └── src/main/… (AndroidManifest.xml, java/com/xenworld/game/*.kt, res/…)
└── README.md
```

> Si descomprimes y ves `Xenworld/Xenworld/.github/…`, mueve el contenido un nivel arriba.

### 5) Subir todo a GitHub (push)

1. En GitSync entra en el repo `Xenworld` → **Sincronizar / Commit**.
2. GitSync detectará todos los archivos nuevos. Mensaje: `v1: primera version`.
3. Elige rama **`main`** y pulsa **Commit + Push** (o "Subir").

### 6) Ver cómo GitHub compila la APK

1. Abre **github.com/tomatesyverduras/Xenworld** en el navegador → pestaña **Actions**.
2. La primera vez GitHub pide permiso para workflows: pulsa **“I understand…” / Enable**.
3. Entras en la ejecución *“v1: primera version”* y esperas el ✓ verde
   (la primera vez tarda 5–15 min: instala SDK, Gradle y dependencias).
4. Al terminar: clic en la ejecución → sección **Artifacts** → **`Xenworld-APKs`**.
5. Descarga el ZIP, descomprímelo y abre **`Xenworld-debug-*.apk`**.
6. Si Android bloquea la instalación: *Ajustes de seguridad → permitir instalar
   apps de este origen* (es normal en APKs fuera de Play Store; Play Protect
   puede avisar porque es una firma de debug).

### 7) Para cada cambio posterior

Editar → GitSync **sincronizar/push** → en 5–10 min tienes la APK nueva en Actions.
Y para publicar una versión: en GitHub web, **Releases → Draft a new release**,
tag `v0.1.0` → se crea la Release con la APK adjunta sola.

## 🛠 Estructura del proyecto

| Archivo | Qué es |
|---|---|
| `.github/workflows/build-apk.yml` | La receta de compilación en la nube |
| `app/build.gradle.kts` | SDK 35, minSdk 26, Filament 1.64.1 desde Maven Central |
| `…/game/MainActivity.kt` | Filament (Engine/Scene/mallas), UI táctil, bucle de frames |
| `…/game/World.kt` | Mundo voxel, ruido procedural, guardado `world.bin` |
| `…/game/PlayerController.kt` | Física AABB, natación/vuelo, raycast DDA |
| `…/game/Blocks.kt` | Tipos de bloque y colores/materiales por cara |
| `app/src/main/res/` | Icono (cubo voxel), tema, textos |

> Nota: `gradlew` y `gradle-wrapper.jar` **no** se suben a propósito (GitSync
> maneja mejor solo texto). El workflow los genera en cada compilación.

## 🔐 Firma de release (cuando quieras publicar de verdad)

La APK *debug* sirve para instalar y jugar. La *release* que genera Actions va
**sin firmar** (`-unsigned`) y Android no la instalará hasta firmarla:

1. Genera una keystore una vez (en cualquier PC con Java:
   `keytool -genkeypair -keystore xenworld.keystore -alias xenworld -keyalg RSA -keysize 2048 -validity 10000`)
   y guárdala muy bien: si la pierdes, no podrás actualizar la app en los móviles.
2. En GitHub: **Settings → Secrets → Actions** crea `KEYSTORE_BASE64` (tu keystore
   en base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`.
3. Añade el bloque `signingConfigs` en `app/build.gradle.kts` leyéndolos de
   `System.getenv(...)`. TODO documentado: dímelo en el chat y te lo dejo hecho.

## 🚧 Roadmap (siguientes versiones)

- [ ] Texturas con atlas (UV + `Texture`) en Filament, como el prototipo web.
- [ ] Mundo por chunks con streaming (mundo infinito) y mallado solo del chunk editado.
- [ ] Sonidos (bloques, pasos) y música procedural.
- [ ] Animales/mobs sencillos y ciclo de vida (animales que pastan, zombies de noche).
- [ ] Multijugador con `server-plugin` de Perchance / relay propio.
- [ ] Inventario con conteo (modo supervivencia) y guardado por semillas múltiples.

## 💻 Compilar en local (opcional, si algún día tienes PC)

Android Studio → *Open* esta carpeta → Gradle sincroniza solo (genera el wrapper
con *Generate Gradle Wrapper* si hace falta) → ▶ Run en tu móvil.

## 🎮 Controles

| Acción | Táctil | Teclado |
|---|---|---|
| Mover | Joystick izquierdo | WASD / flechas |
| Mirar | Arrastrar derecha | Ratón (solo prototipo web) |
| Saltar / nadar | ⬆ (mantener) | Espacio |
| Romper | ⛏ (mantener) | — |
| Poner bloque | 🧱 | — |
| Volar | Botón ✈ Volar | F |
| Elegir bloque | Hotbar | 1–9, 0 |
| Día/Noche | ☀/🌙 | — |
| Nuevo mundo | 🌍 | — |
