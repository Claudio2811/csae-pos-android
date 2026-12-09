package cl.csae.mobile.data.pos

// **Port a csae-cloud (2026-10-21):** modelos de dominio del POS.
//
// Son los que consume la UI (Compose). No son DTOs: no tienen @SerialName
// ni dependen del shape de la API.
//
// El cambio de fondo del port: en el backend Azure el POS recibia una
// membresia y una lista de servicios "sueltos". En csae-cloud la unidad que
// habilita el consumo es la ASIGNACION (comensal + servicio + contrato +
// empresa), y es la que trae el PRECIO OFICIAL. Un comensal puede estar en
// varias empresas, asi que el mismo servicio puede aparecer mas de una vez
// (una fila por empresa/contrato).

/** Ficha del comensal con los servicios que puede pedir. */
data class ComensalPOS(
    val id: String,
    val rut: String,
    val nombre: String,
    val apellido: String,
    val nombreCompleto: String,
    /** 'activo' | 'inactivo' | 'bloqueado'. */
    val estado: String,
    val activo: Boolean,
    val servicios: List<ServicioPOS>,
)

/** Un servicio que el comensal puede consumir, con su empresa y contrato. */
data class ServicioPOS(
    val servicioId: String,
    val codigo: String,
    val nombre: String,
    val descripcion: String?,
    /** Precio oficial (CLP). Sale de la asignacion; si la asignacion no lo
     *  define, del catalogo del servicio. */
    val precio: Long,
    val ivaIncluido: Boolean,
    val empresaId: String,
    val empresaRazonSocial: String?,
    val contratoId: String,
    val contratoNumero: String?,
    /** true si el comensal ya consumio este servicio hoy. */
    val yaConsumido: Boolean,
)

/**
 * Resultado de registrar un consumo.
 *
 *  - Confirmado: el backend lo acepto (o ya existia: duplicado idempotente).
 *  - Pendiente: no hay red; el consumo queda en la cola local y el
 *    ConsumoSyncWorker lo sube cuando vuelva la conexion.
 */
sealed interface RegistrarConsumoResult {
    data class Confirmado(
        /** id del consumo en el backend. */
        val consumoId: String,
        /** id local (client_id) con el que se envio. */
        val localId: String,
        val precio: Long,
        val fechaConsumo: String,
        /** true si el backend ya tenia el consumo (reintento idempotente). */
        val duplicado: Boolean = false,
    ) : RegistrarConsumoResult

    data class Pendiente(
        val localId: String,
        val mensaje: String,
    ) : RegistrarConsumoResult
}

/**
 * El backend rechazo el consumo con un 4xx (o un 'conflict'/'error' del
 * push). NO se reintenta: la operacion es invalida.
 */
class PosConsumoRechazadoException(
    val mensaje: String,
    val code: Int,
    val detail: String,
) : RuntimeException(mensaje)

/** No se encontro el comensal (ni en el cache local ni en el servidor). */
class ComensalNoEncontradoException(
    val rut: String,
) : RuntimeException("No se encontro un comensal con el RUT $rut.")
