# CSAE POS · App Android

App nativa para el **Punto de Venta** y el **kiosco self-service** de los casinos
de alimentación empresarial en Chile. Kotlin + Jetpack Compose, **offline-first**
(la red se puede caer horas y el operador sigue trabajando).

- `applicationId` / `namespace`: `cl.csae.pos` · paquetes Kotlin: `cl.csae.mobile.*`
- `versionCode` 30 · `versionName` 2.0.0-csaecloud · minSdk 26 · target/compile 35
- Backend: [`csae-cloud`](https://github.com/Claudio2811/csae-cloud) — Cloudflare Workers + D1

---

## 1. Qué hace

| Flujo | Pantalla | Detalle |
|---|---|---|
| POS atendido | `Tickets` | Login de operador, búsqueda de comensal por RUT, servicios del día, cobro en pantalla e impresión del ticket. |
| Kiosco / Totem | `Totem` | El comensal se autentica con RUT + PIN, elige servicio, consume e imprime. |
| Validación de tickets | `Scanner` | Lee el QR (`csae:consumir:<consumoId>`) y consulta el estado del consumo. |
| Offline | `Home` | Catálogo cacheado en Room; los consumos se encolan y se sincronizan solos cuando vuelve la red. |

**El ticket ES un consumo** en estado `registrado`. No hay tabla de tickets: cuando se
cobra, el consumo pasa a `consumido`. El QR lleva el `id` del consumo.

---

## 2. Stack

| Capa | Librería | Versión |
|---|---|---|
| Lenguaje | Kotlin | 2.0.20 |
| UI | Jetpack Compose (Material 3, BOM 2024.09.02) | — |
| DI | Hilt + KSP | 2.52 |
| Networking | Retrofit + OkHttp + kotlinx-serialization | 2.11 / 4.12 / 1.7.3 |
| Base local | Room + SQLCipher (cifrada en reposo) | 2.6.1 / 4.6.1 |
| Cola de sync | WorkManager + hilt-work | 2.9.1 |
| Tokens | DataStore Preferences | 1.1.1 |
| QR | CámaraX + ML Kit Barcode | 1.3.4 / 17.3.0 |
| Build | AGP 8.5.2 · Gradle 8.9 · JDK 21 | — |

Cero dependencias agregadas a mano: el generador de QR (`data/qr/QrEncoder.kt`,
ISO/IEC 18004) y el núcleo ESC/POS (`data/impresion/`) están implementados en el repo.

---

## 3. Estructura

```
app/src/main/java/cl/csae/mobile/
  CsaeApp.kt              @HiltAndroidApp
  MainActivity.kt         @AndroidEntryPoint, deep link csae://consumir/<id>
  data/
    auth/                 AuthApi, AuthRepository, TokenStore, TotemOperatorSession
    api/                  Envelope de error {error:{code,message,details}}
    catalogo/             CatalogoApi/Repository + DAOs de comensales, servicios,
                          contratos, empresas y asignaciones (cache Room)
    consumos/             ConsumoEntity/Dao, ConsumoSyncManager, ConsumoSyncWorker
    kiosko/               KioskoApi/Repository (token del comensal)
    pos/                  PosApi, PosRepository, DeviceIdProvider
    qr/                   QrEncoder (generador propio) + parser del payload
    impresion/            EscPos, Comprobante, ComprobanteRenderer, BluetoothSpp,
                          ImpresionRepository, PreferenciasImpresora
  di/                     AppModule (red + base + repositorios)
  nav/                    AppNavGraph, Routes
  ui/                     login, home, tickets, comensales, scan, totem, impresion,
                          qr, components, theme
```

`docs/arquitectura/` guarda las decisiones de diseño que applies a esta app
(ADR-003 offline-first, ADR-004 impresión Bluetooth).

---

## 4. Build

**Requisitos:** JDK 21, Android SDK 35 (build-tools 35.0.0+). El JBR 25 de Android
Studio **no** es compatible con AGP 8.5.2.

```powershell
# Windows
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.12.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
.\gradlew.bat :app:assembleDebug
```

```bash
# macOS / Linux
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=$HOME/Library/Android/sdk   # o ~/Android/Sdk
./gradlew assembleDebug
```

Salida: `app/build/outputs/apk/debug/app-debug.apk` (o `release/app-release.apk`).

### Release firmado

El keystore **no** está en el repo. Sin `app/keystore.properties` el release igual
compila, pero firma con la clave de debug (útil para CI, inservible para instalar
sobre la versión de producción):

```properties
# app/keystore.properties  (local, gitignored)
RELEASE_STORE_FILE=app/keystore/csae-pos-release.keystore
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=...
RELEASE_KEY_PASSWORD=...
```

### Cambiar la URL del backend

Por defecto apunta a `https://csae-cloud.claudiolo2811.workers.dev/`. Para otro
entorno, sin tocar el repo:

```powershell
.\gradlew.bat :app:assembleRelease -PcsaeApiBaseUrl=https://mi-host/
```

La URL **debe** terminar en `/` (Retrofit la concatena tal cual).

---

## 5. Tests

```powershell
.\gradlew.bat :app:testDebugUnitTest          # unitarios (sin device)
.\gradlew.bat :app:assembleDebugAndroidTest   # instrumentados
```

El test instrumentado `data/impresion/ComprobanteRenderTest` deja el comprobante
renderizado en `/sdcard/Android/data/cl.csae.pos/files/comprobante-prueba.png`
para revisión visual (acentos, montos cuadrados, QR nítido y centrado).

---

## 6. Impresión de tickets

Bluetooth Classic (**SPP**, no BLE) contra printers térmicas ESC/POS estándar de
58/80 mm. **No** usa SDK del fabricante: la 3nStar PPT305BT escucha solo en el UUID
SPP estándar `00001101-0000-1000-8000-00805F9B34FB` y el JAR del fabricante usa un
UUID RFCOMM propio que nunca conecta.

- El comprobante se **rasteriza completo** (texto + QR) en un bitmap de 640 dots y
  se envía con `GS v 0`: así los acentos salen bien sin depender del code page.
- El módulo del QR cae en un número **entero** de dots; si queda partido, el borde
  se difumina y los lectores fallan.
- Timeout de conexión 3 s, 3 reintentos, mensajes al operador sin códigos internos.
- Permisos `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` en runtime (Android 12+).

Detalle completo en [`docs/arquitectura/adr-004-bluetooth-printer.md`](docs/arquitectura/adr-004-bluetooth-printer.md).

---

## 7. Modo kiosco

La app **no** se fija nunca: no usa `startLockTask` ni `DevicePolicyManager`. La
salida del modo Totem la controla la propia app, con diálogo de **PIN de
administrador**. El POS tampoco queda bloqueado por el sistema.

---

## 8. Deep link

`csae://consumir/<consumoId>` abre la app en la validación del consumo.
Ojo: Compose Navigation solo resuelve el intent de arranque; para llegar con la app
ya abierta hay que delegar en `navController.handleDeepLink(intent)` desde
`MainActivity.onNewIntent`.

---

## 9. Documentos

- [`HANDOVER-PORT-CSAE-CLOUD.md`](HANDOVER-PORT-CSAE-CLOUD.md) — el port completo
  desde el backend .NET a `csae-cloud`: mapa de cambios de contratos, decisiones y
  verificaciones hechas en el teléfono.
- [`docs/arquitectura/adr-003-offline-pos.md`](docs/arquitectura/adr-003-offline-pos.md)
- [`docs/arquitectura/adr-004-bluetooth-printer.md`](docs/arquitectura/adr-004-bluetooth-printer.md)

---

## 10. Pitfalls conocidos

1. **JDK 25 no sirve** con AGP 8.5.2. Usar JDK 21.
2. **`BuildConfig` vive en `cl.csae.pos`** (el namespace), no en `cl.csae.mobile`.
3. **SQLite INTEGER no es booleano JSON**: el Room serializa con
   `FlexibleBooleanSerializer`.
4. **`Zod` no acepta `null` en `.optional()`**: usar `explicitNulls = false`.
5. **El backend valida el DV del RUT** (multiplicadores 2..7): un RUT con DV
   inválido se rechaza antes de llegar a la app.
6. **`POST .../cobrar` sin body devuelve 500**: mandarlo siempre, aunque vaya vacío.
7. **El token del kiosco es del comensal**, no del operador.
8. **En MIUI**, `adb install` falla con `INSTALL_FAILED_USER_RESTRICTED` si el
   teléfono está bloqueado o si la app corre en `startLockTask`; un
   `am force-stop` previo lo resuelve.
9. **La base local está cifrada con SQLCipher**: la clave (32 bytes aleatorios)
   vive en `EncryptedSharedPreferences` (Keystore). Una base plana de una
   versión anterior se migra sola en el primer arranque (`MigracionCifrado`):
   lee todo, respalda el archivo, crea la base cifrada, copia en transacción y
   compara el conteo por tabla antes de borrar el respaldo. Si algo falla se
   restaura la base plana y la app sigue funcionando sin cifrar. Si el Keystore
   no está disponible, NO se cifra con una clave derivada del dispositivo: se
   abre sin cifrar y se avisa en el log (`CsaeDB`).
10. **`System.loadLibrary("sqlcipher")`** se carga en `CsaeApp` y además en el
   `init` de `ClaveBaseDatos`: Hilt inyecta los campos de la Application antes
   de `onCreate()`, así que la base puede abrirse primero.
