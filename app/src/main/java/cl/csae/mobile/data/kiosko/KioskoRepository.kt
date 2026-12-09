package cl.csae.mobile.data.kiosko

import cl.csae.mobile.data.api.ApiErrorExtractor
import cl.csae.mobile.util.RutHelper
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **Port a csae-cloud (2026-10-21):** flujo del kiosco (Totem).
 *
 * ## El flujo real en csae-cloud
 *
 * ```
 * 1. Operador del totem abre el kiosco  -> login de operador (rol=totem)
 * 2. Comensal tipea RUT + PIN           -> POST /portal-api/kiosko/login
 * 3. App pide los servicios del comensal -> GET  /portal-api/kiosko/me
 * 4. Comensal elige un servicio          -> POST /portal-api/kiosko/consumir
 * ```
 *
 * ## El PIN
 *
 * El PIN del comensal se DERIVA del RUT: son los ultimos 4 digitos del
 * cuerpo numerico (ver `RutHelper.computePin` y `src/lib/pin.ts` del
 * backend). Ej: RUT 12345678-5 -> PIN 5678. La app lo auto-sugiere en la
 * pantalla de ingreso; el backend SIEMPRE recomputa y compara.
 *
 * ## Sesion
 *
 * El token del kiosco es del COMENSAL (`rol=comensal`) y vive en
 * [KioskoSession], separado del token del operador POS. Si no, se pisarian.
 */
@Singleton
class KioskoRepository @Inject constructor(
    private val api: KioskoApi,
    private val session: KioskoSession,
) {

    /**
     * Autentica al comensal (RUT + PIN) y abre la sesion de kiosco.
     */
    suspend fun loginComensal(rut: String, pin: String): Result<KioskoComensal> {
        return try {
            val canonico = RutHelper.canonizarConDv(rut)
            if (canonico.isBlank()) {
                return Result.failure(IllegalArgumentException("Ingresa un RUT valido."))
            }
            val response = api.login(KioskoLoginRequest(rut = canonico, pin = pin))
            session.save(response.token)
            val comensal = response.comensal
                ?: KioskoComensal(id = "", nombre = "", casinoId = null)
            Result.success(comensal)
        } catch (e: Exception) {
            Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
        }
    }

    /**
     * Ficha del comensal de la sesion + los servicios que puede pedir.
     */
    suspend fun servicios(): Result<KioskoMeData> {
        return try {
            val bearer = session.bearer()
                ?: return Result.failure(IllegalStateException("No hay sesion de kiosco abierta."))
            Result.success(api.me(bearer).data)
        } catch (e: Exception) {
            Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
        }
    }

    /**
     * Consume un servicio en nombre del comensal autenticado.
     */
    suspend fun consumir(
        servicioId: String,
        contratoId: String,
        empresaId: String,
        dispositivoId: String? = null,
    ): Result<KioskoConsumirData> {
        return try {
            val bearer = session.bearer()
                ?: return Result.failure(IllegalStateException("No hay sesion de kiosco abierta."))
            val response = api.consumir(
                authorization = bearer,
                request = KioskoConsumirRequest(
                    servicioId = servicioId,
                    contratoId = contratoId,
                    empresaId = empresaId,
                    dispositivoId = dispositivoId,
                ),
            )
            Result.success(response.data)
        } catch (e: Exception) {
            Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
        }
    }

    /** Cierra la sesion del comensal (el operador del totem sigue logged). */
    fun cerrarSesion() {
        session.clear()
    }

    /** PIN sugerido para el RUT (derivado, para autocompletar). */
    fun pinSugerido(rut: String): String = RutHelper.computePin(rut)
}
