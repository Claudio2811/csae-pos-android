# ADR-003 · POS y Kiosko Offline-First con SQLite Cifrado

**Estado:** Aceptado
**Fecha:** 2026-07-24
**Sprint:** 0 (setup) — Implementación en F4.5

## Contexto

Los casinos industriales chilenos tienen internet inestable. El POS y el kiosko deben seguir funcionando aunque la red caiga durante horas o incluso días. La app debe:
- Operar sin conexión.
- Sincronizar datos maestros (comensales, servicios, turnos) cuando hay red.
- Encolar consumos hechos offline y sincronizarlos después.

## Opciones consideradas

| Opción | Descripción | Pros | Contras |
|--------|-------------|------|---------|
| **A. Solo encolar consumos** | Cache mínimo, encolar y sincronizar. | Simple. | Pierde operatividad sin comensales cargados. |
| **B. Cache local completo + sync** | Cache de comensales, servicios, turnos en SQLite. Sync incremental. | 100% offline. | Más complejo, ~25 MB de cache. |
| **C. PWA web** | Web app con Service Workers. | Multiplataforma. | Bluetooth printing inestable, modo kiosko débil. |

## Decisión

**Opción B: Cache local completo + sync incremental.**

La app Android cachea localmente en SQLite cifrado (SQLCipher) todos los datos necesarios para operar: comensales, servicios habilitados, asignaciones, turnos, días laborables, empresas, contratos. Sincroniza incrementalmente con el backend cada 5-30 minutos (adaptativo según calidad de red).

## Consecuencias

### Positivas
- Operación 100% offline durante 72+ horas.
- Robusto frente a internet inestable.
- Replica con seguridad el patrón de los casinos.

### Negativas
- ~25 MB de cache por casino (aceptable).
- Complejidad del sync (del lado Android).
- Conflictos a manejar (backend rechaza consumo offline, marca para revisión).

## Datos que se cachean

- comensal (datos personales)
- membresia (comensal × casino)
- servicio (catálogo)
- servicio_habilitado_empresa (precio pactado)
- asignacion_servicio (servicios permitidos por comensal)
- turno + excepcion_turno
- dia_laborable (60 días)
- empresa + empresa_restaurante
- contrato vigente
- comensal_pin (hasheado)

## Datos que NO se cachean

- consumo histórico
- liquidacion
- reclamo
- audit_log
- tickets ya impresos

## Implementación

- **Cache:** Room 2.6+ (SQLite type-safe).
- **Cifrado:** SQLCipher 4.5+ con clave en Android Keystore.
- **Sync:** WorkManager (no AlarmManager ni coroutines sueltas).
- **Adaptive:** 5 min en good, 30 min en poor, pause en offline.
- **Conflictos:** marcados con estado `conflicto`, no se borran.

## Pendiente

- [ ] Definir el formato exacto de las 9 tablas locales (en addendum `07-`).
- [ ] Implementar `ConsumoValidatorLocal` que valida contra el cache antes de enviar.
- [ ] Tests E2E: simular 72h offline, validar invariantes.
