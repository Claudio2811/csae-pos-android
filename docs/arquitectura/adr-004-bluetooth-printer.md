# ADR-004 · Impresoras Bluetooth ESC/POS Estándar

**Estado:** Aceptado
**Fecha:** 2026-07-24
**Sprint:** 0 (setup) — Implementación en F5/F5.5

## Contexto

El POS y el kiosko deben imprimir un ticket físico (58mm o 80mm) tras cada consumo. Necesitamos decidir:
- Tipo de impresora (Bluetooth, USB, WiFi).
- Lenguaje de comandos (ESC/POS, propietario).
- Librería Android.

## Opciones consideradas

| Opción | Descripción | Pros | Contras |
|--------|-------------|------|---------|
| **A. Bluetooth ESC/POS genérica** | Cualquier impresora compatible con el estándar. | Barato, cualquier marca sirve. | Compatibilidad variable. |
| **B. Impresora propietaria con SDK** | Marca única (Epson, Star, Brother). | SDK robusto. | Vendor lock-in, más caro. |
| **C. Imprimir vía red** | Impresora WiFi/Ethernet con protocolo TCP. | Sin Bluetooth. | Requiere WiFi, más caro. |

## Decisión

**Opción A: Bluetooth ESC/POS genérica.**

El 95% de las impresoras térmicas de tickets del mercado chileno soportan ESC/POS vía Bluetooth Classic (SPP). Usamos librerías estándar de la comunidad Android.

## Consecuencias

### Positivas
- Bajo costo de hardware (CLP $30-80k por impresora).
- Cero vendor lock-in.
- Mismo código funciona con cualquier marca.

### Negativas
- Compatibilidad variable entre marcas. **Mitigación:** catálogo de impresoras certificadas + smoke test con cada modelo en el casino piloto.
- Reconexión puede ser lenta en algunos modelos.

## Implementación

**Estado (2026-10-22): implementada en la app Android (POS + kiosko).** El
portal web sigue fuera: el sandbox del browser no expone Bluetooth
Classic, asi que desde el navegador solo se podria via WebUSB.

### Decisiones de implementacion que se desviaron del plan original

- **Sin librerias de comunidad.** El plan era `escpos-coffee` o
  `bluetooth-escpos-print`. Se implemento con el framework de Android
  (`BluetoothSocket` + `UUID SPP estandar`) y los comandos ESC/POS a mano.
  Motivo: el SDK del fabricante (3nStar `posprinterconnectandsendsdk.jar`,
  que esta en `C:\dev\ParkSurAndroidApp\app\libs\`) usa un **UUID RFCOMM
  INTERNO PROPIO** y la PPT305BT escucha SOLO en el UUID SPP estandar
  `00001101-0000-1000-8000-00805F9B34FB`: con el SDK, `connectBtPort`
  fallaba siempre con la misma MAC. Ver "Lecciones" mas abajo.
- **El ticket se rasteriza.** El comprobante se dibuja entero en un
  `Bitmap` (texto + QR) y despues se convierte a un raster 1-bit con
  `GS v 0`. Asi el code page de la impresora no importa y los acentos
  ("Almuerzo", "Perez", tilde) salen bien.
- **El QR va como raster de la matriz.** La app ya trae un generador de QR
  propio (`data/qr/QrEncoder.kt`, ISO/IEC 18004, sin dependencias). El
  modulo del QR se dibuja en un numero ENTERO de dots: si el modulo queda
  partido, el borde se difumina y los lectores de codigo fallan.

### Piezas

| Pieza | Ubicacion | Que hace |
|---|---|---|
| `EscPos.kt` | `data/impresion/` | Bitmap -> bytes ESC/POS (`GS v 0`, `ESC @`, `GS V 0` de corte). |
| `Comprobante.kt` | `data/impresion/` | Modelo del comprobante + desglose de IVA. |
| `ComprobanteRenderer.kt` | `data/impresion/` | Dibuja el comprobante (texto + QR) en un `Bitmap` de 576 dots. |
| `BluetoothSpp.kt` | `data/impresion/` | Conexion SPP, timeout 3 s, 3 reintentos. |
| `ImpresionRepository.kt` | `data/impresion/` | Orquesta: render -> ESC/POS -> enviar. |
| `PreferenciasImpresora.kt` | `data/impresion/` | Guarda la MAC de la impresora elegida. |
| `ImpresionViewModel` / `ConfigImpresoraDialog` | `ui/impresion/` | UI: elegir impresora, probar, imprimir. |

### Reglas

- **Conexion:** Bluetooth Classic (SPP profile), no BLE.
- **Comandos:** estandar ESC/POS (init, align, raster, cut).
- **Manejo de errores:** timeout 3 s, reintento 3x, mensaje claro al
  operador (nunca un codigo interno).
- **Permisos:** `BLUETOOTH_CONNECT` (+ `BLUETOOTH_SCAN`) en runtime a partir
  de Android 12; `BLUETOOTH`/`BLUETOOTH_ADMIN` en Android 11 y anteriores.

### Impresoras certificadas

- **3nStar PPT305BT (80 mm)** — **validada** en el piloto (se anuncia como
  `4B-2033PA-79BA` por Bluetooth). Emparejada en el telefono del piloto.
- Epson TM-T20 (USB/Ethernet/Bluetooth) — referencia del ADR, sin validar.
- Brother PJ-723 (Bluetooth) — sin validar.
- Genericas 58mm y 80mm con chipset compatible ESC/POS (la mayoria).

### Lecciones (2026-08-13 / 2026-10-22)

1. **No confiar ciegamente en un SDK vendor de impresoras Bluetooth.** El
   JAR de 3nStar usa un UUID RFCOMM interno y no conecta con la PPT305BT.
   Con `BluetoothSocket` + UUID SPP estandar funciona.
2. **La impresora announces nombre de firmware, no nombre comercial.** La
   3nStar PPT305BT se anuncia como `4B-2033PA-79BA`.
3. **Android 16+ enmascara las MAC en `dumpsys bluetooth_manager`**
   (`XX:XX:XX:XX:79:BA`). La MAC real solo la obtiene la app via
   `BluetoothAdapter.getBondedDevices()`.

### Lecciones de la impresion real (2026-12-11)

La app reportaba "Ticket impreso" pero el papel salia como ruido y gastaba
metro y medio. Cuatro causas, todas silenciosas:

1. **Faltaba el byte de modo `m` en `GS v 0`.** El comando es
   `GS v 0 m xL xH yL yH [datos]`: sin la `m`, la impresora lee el `xL` como
   modo (72 = invalido), descarta el raster y trata los ~50 KB siguientes como
   comandos. Hay test del encabezado para que no vuelva a pasar.
2. **El ancho era 640 dots y el cabezal imprime 72 mm = 576 dots.** La
   PPT305BT es de 80 mm de PAPEL pero su maximo de impresion es 72 mm
   (ficha tecnica). Con 640 el sobrante se enredaba con la linea siguiente.
3. **El raster iba en un solo comando.** El SDK del fabricante
   (`posprinterconnectandsendsdk.jar`) lo parte en **tiras de 24 filas**, un
   `GS v 0` por tira. Con un solo comando (o tiras de 128) la impresora
   imprimia la imagen y despues volvia a interpretar el sobrante como texto.
4. **El envio era un solo `write()` de 50 KB** y a ~83 KB/s, mas rapido de lo
   que la impresora consume (70 mm/s ≈ 40 KB/s). Ahora va en trozos de 1 KB
   con 50 ms de pausa y una pausa antes de cerrar el socket.

Ademas: la app **detecta sola** la impresora conectada (prueba la configurada,
despues las que por nombre parecen termica y al final el resto) y ya no le
pregunta al operador cual usar.

**Como se verifico sin poder leer el papel:** la app vuelca el ultimo payload
en `ultimo-payload.bin`; un script lo renderiza a PNG y otro decodifica el QR
(jsQR). Asi se comprobo que el QR es legible y que el payload mide lo que debe
antes de gastar papel.

## Pendiente

- [x] Confirmar modelos: la 3nStar PPT305BT del piloto sirve.
- [ ] Catalogo final de impresoras certificadas (Epson/Brother sin validar).
- [ ] Smoke test de impresion en cada modelo del catalogo.
- [ ] Version 58 mm: hoy el ancho es fijo en 576 dots (72 mm, el maximo que
      imprime la PPT305BT aunque el papel sea de 80 mm).
- [ ] El PIN del comprobante va impreso como texto; evaluar si el casino
      exige el DTE en el ticket.

