# Port de CSAE-POS a `csae-cloud` — Handover

**Fecha**: 2026-10-22
**App**: `CSAE-POS` v2.0.0-csaecloud (versionCode 30) — `cl.csae.pos`
**Backend nuevo**: `csae-cloud` (Cloudflare Workers + D1 + Hono + TypeScript)
`https://csae-cloud.claudiolo2811.workers.dev`
**Backend viejo**: CSAE Azure (.NET 8 + Azure SQL) `csae-dev-api.azurewebsites.net` — **MUERTO** (HTTP 403)

> **Desde el 2026-12-09 la app vive en su propio repositorio**:
> `C:\Users\claud\.minimax-agent\projects\csae-pos-android` →
> https://github.com/Claudio2811/csae-pos-android (branch `master`).
> Antes vivía en `src/mobile/csae-mobile` dentro del repo .NET legacy, que
> quedó como histórico sin tocar. Los comandos de build de este documento
> asumen la ruta nueva.


---

## 1. Por qué este port

La app apuntaba al backend Azure, que ya no existe. `csae-cloud` es el
reemplazo completo: mismos conceptos de negocio, contratos HTTP distintos.
El port NO es un cambio de URL: es un cambio de modelo de datos.

### Decisiones tomadas por el usuario (2026-10-21)

1. **El ticket ES un consumo en estado `registrado`.** No hay tabla de
   tickets: un ticket emitido es un consumo `registrado`; cuando se cobra
   pasa a `consumido`. El QR lleva el `id` del consumo.
2. **Port completo + APK instalado y probado en el teléfono.**
3. El **concepto "sucursal" desaparece**: `csae-cloud` no tiene sucursales.

---

## 2. Mapa de cambios (viejo → nuevo)

| Concepto | Backend Azure | csae-cloud | Qué hizo la app |
|---|---|---|---|
| Auth | `POST /auth/login {email,password}` | `POST /api/v1/auth/login {identifier,password}` | `AuthApi` + `AuthRepository` reescritos |
| Sucursal | `sucursal_activa_id` en el token | **no existe** (sale `casino_id`) | se borró `CambiarSucursalScreen`, `SucursalResumen`, `cambiar-sucursal` |
| Dispositivo POS | tabla `dispositivo_pos` | **no existe** (`dispositivo_id` es texto libre) | se borró `DispositivosPosApi`, `SeleccionarDispositivo*`; el id es el UUID local (`DeviceIdProvider`) |
| Catálogo | `/comensales` + `/servicios` con `?modifiedSince` | **un** endpoint: `GET /api/v1/sync/pull?since=` | `CatalogoRepository` nuevo; el cursor es `server_timestamp` |
| Membresía | `membresia_id` en el consumo | **no participa**: el consumo es (comensal, servicio, contrato) | `ConsumoEntity` v3 |
| Asignación | no estaba en la app | `asignacion_servicio` (empresa + contrato + precio) | tabla Room `asignaciones` nueva |
| Ticket | tabla `ticket` con `qr_token` | **no existe**: el QR lleva el `consumo_id` | `QrPayload.Consumo` reemplaza `QrPayload.Ticket` |
| Consumir ticket | `POST /pos/tickets/consumir {qrToken}` | `POST /api/v1/consumos/:id/cobrar` | `PosRepository.cobrarTicket` |
| Validar ticket | `POST /pos/tickets/validar {qrToken}` | `GET /api/v1/consumos/:id` | `PosRepository.validarTicket` |
| Registrar consumo | `POST /pos/consumos` | `POST /api/v1/sync/push` (batch) | `PosRepository.registrarConsumo` |
| Kiosko | `POST /pos/totem/consumir` (token del operador) | `/portal-api/kiosko/*` (token del **comensal**) | `KioskoRepository` + `KioskoSession` nuevos |
| Error | RFC 7807 `{type,title,detail}` | `{error:{code,message,details}}` | `ApiErrorEnvelope` + `ApiErrorExtractor` reescritos |
| Roles | `OperadorPos`, `AdminRestaurante`, `Garzon`, `EncargadoSucursal`, `OperadorTotem` | `admin_casino`, `super_admin`, `operador_pos`, `garzon`, `totem`, `viewer` | strings viejos eliminados |

---

## 3. Los contratos que usa la app (verificados contra producción)

Verificados con `scripts/verificar-contratos-app.mjs` del repo `csae-cloud`
(2026-10-22): login, `/auth/me`, `sync/pull` (completo e incremental),
`/comensales?rut=`, `/asignaciones?comensal_id=`, `/consumos`,
`/portal-api/kiosko/login`, `/portal-api/kiosko/me`, `sync/push` (con
reintento idempotente), `GET /consumos/:id`, `POST /consumos/:id/cobrar`,
`DELETE /consumos/:id`.

```
POST /api/v1/auth/login {identifier,password}
  -> {token, expires_in, user_type:'casino'|'empresa', user:{id,username,email,nombre,rol,casino_id}}

GET  /api/v1/sync/pull?since=<cursor>
  -> {data:{server_timestamp, since, casino, empresas[], servicios[], contratos[],
            comensales[], membresias[], asignaciones[], turnos[], truncado}}

POST /api/v1/sync/push {consumos:[{client_id,comensal_id,servicio_id,empresa_id,
                                     contrato_id,fecha_consumo,dispositivo_id?,observaciones?}]}
  -> {data:{server_timestamp, results:[{client_id,status:'created'|'conflict'|'error',
                                        server_id?,duplicate?,error?}], summary}}

GET  /api/v1/consumos/:id      -> {data:{...estado:'registrado'|'consumido'|'anulado'|'revertido'}}
POST /api/v1/consumos/:id/cobrar {dispositivo_cobro?,observaciones?} -> {data:{...}}

POST /portal-api/kiosko/login {rut,pin} -> {token, comensal:{id,nombre,casino_id}}
GET  /portal-api/kiosko/me               -> {data:{comensal, servicios[]}}
POST /portal-api/kiosko/consumir {servicio_id,contrato_id,empresa_id,dispositivo_id?}
```

---

## 4. Decisiones de diseño del port

### 4.1 Catálogo con UN endpoint

`GET /api/v1/sync/pull` reemplaza `/comensales` + `/servicios`. El cursor es
el `server_timestamp`, que va en **UTC con espacio**: `'2026-10-21 12:00:00'`.

> **Pitfall**: NO es un ISO con `T`. La comparación del backend contra la
> columna `updated_at` es TEXTUAL, y el espacio (0x20) ordena antes que `T`
> (0x54). Con ISO, el cliente nunca vería los cambios del mismo día.

`truncado: true` significa que una tabla llenó su límite de 1000 filas:
`CatalogoRepository` hace el pull en bucle hasta que el servidor termine.

### 4.2 La asignación es la que habilita el consumo

El precio oficial sale de `asignacion_servicio.precio` (si es null, del
catálogo del servicio). La app la cachea en Room porque `sync/push` exige
`empresa_id` + `contrato_id` + `precio` del servidor.

Un comensal puede estar en **varias empresas**: el mismo servicio puede
aparecer más de una vez en la ficha (una fila por empresa/contrato).

### 4.3 Idempotencia por `client_id`

El `client_id` ES el id local del consumo (un UUID). El backend tiene un
UNIQUE sobre `consumo_sync.client_id` que actúa de lock: si el dispositivo
reintenta, devuelve el **mismo** consumo con `duplicate: true`.

Verificado en producción:
```
push 1 -> {"client_id":"verif-...","status":"created","server_id":"csm-78f1..."}
push 2 (mismo client_id) -> {"client_id":"verif-...","status":"created","server_id":"csm-78f1...","duplicate":true}
```

### 4.4 `sync/push` devuelve HTTP 200 aunque un item falle

Hay que leer `results[].status` de cada uno:

| status | Qué significa | Qué hace la app |
|---|---|---|
| `created` | aceptado (puede venir `duplicate: true`) | marca `synced`, devuelve `Confirmado` |
| `conflict` | regla de negocio incumplida (un servicio por día) | **no reintenta**, borra el row local, avisa al operador |
| `error` | referencias inválidas | **no reintenta**, borra el row local, avisa al operador |

### 4.5 Offline-first

El POS lee **siempre** del cache local. El consumo se inserta en Room
(`synced = false`) ANTES de pegarle al server. Si no hay red o el server
devuelve 5xx, el consumo queda en la cola y `ConsumoSyncWorker` lo sube
cuando vuelva la conexión.

### 4.6 El PIN del comensal es derivado del RUT

Son los **últimos 4 dígitos del cuerpo** (sin el DV): RUT `12345678-5` →
PIN `5678`. La app lo auto-sugiere (`RutHelper.computePin`); el backend
siempre recomputa y compara (`src/lib/pin.ts`).

### 4.7 El día de negocio es de Chile

`NegocioClock.diaDeNegocio()` usa `ZoneId.of("America/Santiago")`.
Chile continental usa **UTC-3** (CLST) de septiembre a abril, y **UTC-4**
(CLT) de abril a septiembre (el verano chileno es al revés que el hemisferio
norte). Con UTC, la app cambiaría de día a las 21:00 hora de Chile.

---

## 5. Pitfalls encontrados (NO repetir)

1. **`precio: null` NO se puede mandar en `sync/push`.** El schema Zod es
   `z.number().int().nonnegative().optional()` y `.optional()` no acepta
   `null` → **422**. La app lo omite: el `Json` de producción usa
   `explicitNulls = false`, así que un campo null no se serializa.
   *Si cambias el `Json` de `AppModule`, rompés el push.*

2. **`iva_incluido` es INTEGER en SQLite, no booleano JSON.** La fila cruda
   llega como `1` / `0` y el deserializer estricto de kotlinx revienta el
   pull entero. Por eso `ServicioPullDto.ivaIncluido` usa
   `FlexibleBooleanSerializer`.

3. **El RUT se compara LITERAL contra `comensal.rut`**, que se guarda con
   guion: `12345678-5`. Consultar con `123456785` no encuentra nada.
   `RutHelper.canonizarConDv()` deja el RUT en ese formato.

4. **`POST /consumos/:id/cobrar` con body vacío da 500.** El backend hace
   `JSON.parse('')` sin guarda. La app siempre manda un body (aunque sea
   `{"dispositivo_cobro": ...}`).

5. **El kiosko usa el token del COMENSAL**, no el del operador. Son sesiones
   separadas: el token del kiosco vive en `KioskoSession` (su propio
   `EncryptedSharedPreferences`), no en el `SecureTokenStore` compartido
   (que guarda un solo JWT y se pisarian).

6. **El token del operador se agrega por un interceptor global.** Las
   llamadas del kiosco pasan el header `Authorization` **explícito** (con
   `@Header`), porque el interceptor no pisa un header ya presente.

7. ~~**La app nunca imprimió tickets.** No hay ESC/POS, ni `PdfDocument`, ni
   `PrintManager`. El "ticket" era solo texto en pantalla.~~ **Resuelto el
   2026-10-22**: se implementó la impresión por Bluetooth ESC/POS (POS y
   kiosco). Ver la sección 9.

8. **El `tzdata` de Windows para Chile está desactualizado** (responde
   UTC-5). No usar `TimeZoneInfo` de PowerShell para la hora de Chile. En
   Android, `ZoneId.of("America/Santiago")` sí está bien (usa IANA).

---

## 6. Build y prueba

```powershell
cd "C:\Users\claud\.minimax-agent\projects\csae-pos-android"

# tests unitarios
.\gradlew.bat :app:testDebugUnitTest

# APK release (la URL se puede overridear)
.\gradlew.bat :app:assembleRelease
.\gradlew.bat :app:assembleRelease -PcsaeApiBaseUrl=https://mi-host/

# instalar en el teléfono
adb install -r "app\build\outputs\apk\release\app-release.apk"
```

**Pruebas visuales en el teléfono**: usar `movicom` (leer frame + apretar
por nombre), NO coordenadas sueltas. Está en
`agents/mavis/skills/movicom/`, se usa con `scripts/movicom.ps1`.

**Datos de prueba en producción**:
- operador: `operador@casino.cl` (rol `operador_pos`), contraseña en
  `.credenciales-prod.txt` del repo `csae-cloud` (gitignored).
- comensal: RUT `12345678-5`, PIN `5678` (derivado).
- servicios: `srv-001` DES $3500, `srv-002` ALM, `srv-003` CEN, `srv-004` COL.

---

## 7. Dónde está cada cosa

```
app/src/main/java/cl/csae/mobile/
  data/
    api/          ApiErrorEnvelope, ApiErrorExtractor      (envelope {error:{...}})
    auth/         AuthApi, AuthRepository, TokenStore, SecureTokenStore, TotemOperatorSession
    catalogo/     CatalogoApi, CatalogoRepository, AsignacionEntity/Dao,
                  EmpresaEntity/Dao, ContratoEntity/Dao, FlexibleBooleanSerializer
    comensales/   ComensalEntity/Dao, CsaeDatabase
    consumos/     ConsumoEntity v3, ConsumoDao, ConsumoSyncWorker, ConsumoSyncManager
    kiosko/       KioskoApi, KioskoSession, KioskoRepository
    pos/          PosApi, PosRepository, PosModels, DeviceIdProvider
    qr/           QrPayload (Comensal | Consumo | Desconocido), QrPayloadParser
    impresion/    EscPos, Comprobante, ComprobanteRenderer, BluetoothSpp,
                  ImpresionRepository, PreferenciasImpresora
    servicios/    ServicioEntity/Dao
    auth/         AuthApi
  di/AppModule.kt  BASE_URL = BuildConfig.API_BASE_URL
  util/            RutHelper, NegocioClock
```

Base de datos local (Room `csae.db`, versión 3, `fallbackToDestructiveMigration`):
`comensales`, `servicios`, `asignaciones`, `empresas`, `contratos`, `consumos`.

> **Ojo**: al bumpear la versión de Room se borra la cola local de consumos
> pendientes (`synced = 0`). El resto del cache se regenera con el pull.

---

## 8. Verificación en el teléfono (2026-10-22)

Todo esto se probó en el Xiaomi (`7bf96bde`) con `movicom`, contra
producción (`https://csae-cloud.claudiolo2811.workers.dev`):

| Flujo | Resultado |
|---|---|
| Login POS (`/api/v1/auth/login` + `/auth/me`) | 200, muestra casino y rol |
| Pull de catálogo (`/api/v1/sync/pull`) | 200, comensales con RUT formateado |
| Búsqueda offline por RUT | sin request de red, lee el cache de Room |
| Registro de consumo (`/api/v1/sync/push`) | 200, pantalla "Consumo registrado" + QR `csae:consumir:<id>` |
| Regla de un servicio por día | el botón "Registrar" desaparece, 0 requests |
| Kiosco: login operador + RUT + PIN | 200, "Elige tu servicio" con el precio del backend |
| Kiosco: consumo | "Consumo registrado" (queda `consumido` en D1) |
| Kiosco: rechazo | 409 "El comensal ya registro este servicio el dia 2026-10-22" |
| Validar ticket (`GET /consumos/:id`) | 200, estado `registrado` |
| Cobrar ticket (`POST /consumos/:id/cobrar`) | 200, estado `consumido`; el reintento da 400 "Consumo ya fue cobrado" |
| Cobrar ticket **en pantalla** (deep link + botón COBRAR) | "Consumo cobrado / $ 3500 CLP / Ticket cobrado."; en D1 `estado=consumido`, `cobrado_at` y `dispositivo_cobro` |

### Deep link para abrir el cobro

```
adb shell am start -a android.intent.action.VIEW -d "csae://consumir/<consumoId>"
```

Abre directo la pantalla de validar/cobrar (misma idea que el payload del
QR, en formato URI: útil desde un QR impreso o un link del portal).

> **Ojo**: Compose Navigation resuelve solo el deep link del intent de
> **arranque**. Con la app ya abierta, el intent llega por `onNewIntent` y
> hay que pasárselo al NavController (`MainActivity.onNewIntent` →
> `navControllerRef?.handleDeepLink(intent)`). Sin eso, el deep link no
> hace nada hasta que la app se reinicie.

### Pitfall: el teclado abierto se come los toques

En MIUI, `adb shell input keyevent 111` (ESCAPE) **no** cierra el teclado:
la ventana del IME sigue abierta e intercepta los toques, así que apretar
un botón que quede debajo del teclado no hace nada (ni siquiera falla en
el log). El cierre real es `adb shell input keyevent 4` (BACK, que en la
pantalla de login solo cierra el teclado). Verificar con:

```
adb shell dumpsys input_method | Select-String "mInputShown|mImeWindowVis"
```

`mInputShown=false` / `mImeWindowVis=0` = teclado cerrado.

### Pitfall: instalar el APK en MIUI

En MIUI/HyperOS, `adb install` levanta el diálogo "Instalar" del sistema
de Seguridad. **Si el teléfono está bloqueado (con PIN), el diálogo se
oculta al instante y el install muere con `INSTALL_FAILED_USER_RESTRICTED:
Install canceled by user`** — sin ventana visible, parece un problema de
permisos. La solución es desbloquear el teléfono y apretar "Instalar"
(tip automatizable con `uiautomator dump` + `input tap` sobre el nodo
`text="Instalar"`).

Los settings que parecen la solución (`adb_install_need_confirm 0`,
`verifier_verify_adb_installs 0`, `package_verifier_enable 0`,
`install_non_market_apps 1`, `appops set com.android.shell
REQUEST_INSTALL_PACKAGES allow`, `locksettings set-disabled true`) **no
sirven**: MIUI los revierte. El único que importa es el desbloqueo.

**Y con la app corriendo en modo kiosco (`startLockTask`) el install
también falla**: MIUI cancela la instalación sin mostrar el diálogo
(0 taps posibles). Con `adb shell am force-stop cl.csae.pos` antes de
instalar, el install pasa directo, sin diálogo y sin taps.

> **Resuelto el 2026-10-22**: el pineo automático en cada arranque se
> eliminó. `onPostResume` llamaba `startLockTask()` siempre, y eso además
> de molestar (el aviso de "pantalla fijada" de MIUI en cada apertura del
> POS) rompía la instalación por adb. Decisión final: **la app no se fija
> nunca**, ni en el POS ni en el Totem. El kiosco del comedor se controla
> solo con la app: el diálogo de "Salir del modo kiosko" (PIN admin)
> intercepta el botón back en la ruta Totem, así que el comensal no sale
> del kiosco ni llega al POS, y como el diálogo es propio de la app no
> aparece ningún aviso del sistema. El POS y el scanner van en fullscreen
> normal.

Para ver el estado real del bloqueo en MIUI:
`adb shell dumpsys window | Select-String "mDreamingLockscreen"` — en
MIUI el flag se llama `mDreamingLockscreen`, **no** `mShowingLockscreen`
(que es el de AOSP); con el nombre equivocado parece que el teléfono
está desbloqueado cuando no lo está.

### Pitfall: los datos del seed tienen invariantes

El backend valida el **DV del RUT** y el kiosko autentica al comensal con
el **PIN derivado del RUT** (últimos 4 dígitos del cuerpo, sin el DV). Si
se siembra un RUT con DV inválido o el PIN universal `1234`, el kiosko
rechaza a esos comensales con "RUT invalido" o "clave incorrecta".

En `csae-cloud` esto quedó cubierto por `tests/seed.test.ts` (falla si el
seed tiene un DV inválido o un PIN que no sea el derivado de su RUT) y
por `scripts/verificar-pin-seed.mjs --d1` (audita seed.sql y D1 prod).

---

## 9. Impresión de tickets (2026-10-22)

**Estado: implementada en POS y kiosco.** Antes de esta sección la app no
imprimía nada: el "ticket" era texto en pantalla.

### Piezas

| Pieza | Ubicación | Qué hace |
|---|---|---|
| `EscPos.kt` | `data/impresion/` | Bitmap → bytes ESC/POS (`GS v 0` raster, `ESC @`, `GS V 0` corte). |
| `Comprobante.kt` | `data/impresion/` | Modelo del comprobante + desglose de IVA. |
| `ComprobanteRenderer.kt` | `data/impresion/` | Dibuja texto + QR en un bitmap de 640 dots (80 mm). |
| `BluetoothSpp.kt` | `data/impresion/` | Conexión SPP, timeout 3 s, 3 reintentos. |
| `ImpresionRepository.kt` | `data/impresion/` | Orquesta render → ESC/POS → envío. |
| `PreferenciasImpresora.kt` | `data/impresion/` | Guarda la MAC de la impresora elegida. |
| `ImpresionViewModel` · `ConfigImpresoraDialog` | `ui/impresion/` | Elegir impresora, probar, imprimir. |

### Decisiones

- **Sin SDK del fabricante.** El JAR de 3nStar (`posprinterconnectandsendsdk.jar`)
  usa un UUID RFCOMM interno y **nunca** conecta con la PPT305BT, que escucha
  solo en el UUID SPP estándar `00001101-0000-1000-8000-00805F9B34FB`.
- **El comprobante se rasteriza entero** (texto + QR) para que los acentos
  salgan bien sin depender del code page de la impresora.
- **El módulo del QR cae en un número entero de dots**: si queda partido, el
  borde se difumina y los lectores de código fallan.
- **El TOTAL es siempre el `precio` que cobra el backend**, no un recálculo
  local: la app no replica la regla de IVA.
- Permisos `BLUETOOTH_CONNECT` (+ `BLUETOOTH_SCAN`) en runtime desde Android 12.

### Verificado

- Render del comprobante revisado visualmente (PNG del test instrumentado
  `data/impresion/ComprobanteRenderTest`): acentos correctos, montos cuadrados
  (5.042 + 958 = 6.000), QR nítido y centrado.
- 3nStar PPT305BT emparejada en el teléfono del piloto como `4B-2033PA-79BA`
  (perfil SPP). El sufijo `79:BA` coincide con la MAC del casino
  `DC:0D:30:D5:79:BA`. En Android 16+ la MAC real sale enmascarada de
  `dumpsys`; la app la obtiene de `BluetoothAdapter.getBondedDevices()`.

### Impresión real verificada (2026-12-09)

Prueba **en la impresora física** (3nStar PPT305BT encendida), en el Xiaomi
`7bf96bde` con el release firmado instalado:

| Paso | Resultado |
|---|---|
| Permiso `BLUETOOTH_CONNECT` | el diálogo lo pide la app; hay que apretar "Permitir" |
| Lista de impresoras emparejadas | aparece `4B-2033PA-79BA` con su MAC real `DC:0D:30:D5:79:BA` |
| "Usar esta" | "Impresora configurada: 4B-2033PA-79BA" |
| "Probar impresión" | "Ticket de prueba enviado a 4B-2033PA-79BA." |
| Consumo real (Ana Martínez Silva, Almuerzo $5.500, `csm-e7219659-cecb-4120-ada4-902a422bb3f1`) | "Consumo registrado" + QR `csae:consumir:<id>` |
| "Imprimir ticket" | "Ticket impreso en 4B-2033PA-79BA." |

O sea: **la impresión funciona de punta a punta** — el ticket sale de la
impresora real con el comprobante y su QR.

> **Cómo se corrió esa prueba**: ese día `csae-cloud` estaba caído (la ruta
> `workers.dev` de la cuenta de Cloudflare devolvía `error code: 1042` en
> todas las URLs), así que el backend se levantó **local** con
> `wrangler dev --ip 0.0.0.0 --port 8787` (con `schema.sql` + `seed.sql`
> aplicados a la D1 local) y la app se compiló apuntando ahí:
>
> ```powershell
> .\gradlew.bat :app:assembleDebug "-PcsaeApiBaseUrl=http://<IP-DEL-PC>:8787/"
> ```
>
> El manifiesto tiene `android:usesCleartextTraffic="true"`, así que el
> cleartext a una IP LAN funciona. En el seed local el operador es
> `operador@casino.cl` / `operador123`.

Detalle completo en [`docs/arquitectura/adr-004-bluetooth-printer.md`](docs/arquitectura/adr-004-bluetooth-printer.md).

