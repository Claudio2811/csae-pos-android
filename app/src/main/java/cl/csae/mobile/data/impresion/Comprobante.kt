package cl.csae.mobile.data.impresion

import java.text.NumberFormat
import java.util.Locale

/**
 * Datos del comprobante de consumo que se imprime en la impresora termica.
 *
 * En csae-cloud NO existe la tabla de tickets: el "ticket" ES un consumo en
 * estado `registrado` (o `consumido` si ya se cobro). El comprobante lleva
 * el `id` del consumo, que es lo que permite validar y cobrar despues
 * (`GET /api/v1/consumos/:id`, `POST /api/v1/consumos/:id/cobrar`).
 *
 * El QR del comprobante es el mismo que muestra la app en pantalla:
 * `csae:consumir:<consumoId>`.
 */
data class Comprobante(
    /** Id del consumo (en el QR y al pie del comprobante). */
    val consumoId: String,
    /** Fecha ya formateada para imprimir, p.ej. "22-10-2026 13:45". */
    val fecha: String,
    /** Razon social del casino (encabezado). */
    val casinoNombre: String,
    /** Nombre completo del comensal. */
    val comensalNombre: String,
    /** RUT del comensal, formateado. */
    val comensalRut: String,
    /** Razon social de la empresa cliente. */
    val empresaNombre: String,
    /** RUT de la empresa cliente (puede ser null). */
    val empresaRut: String? = null,
    /** Numero de contrato (puede ser null). */
    val contratoNumero: String? = null,
    /** Nombre del servicio consumido. */
    val servicioNombre: String,
    /** Precio cobrado: el que puso el backend (el de la asignacion). */
    val precio: Long,
    /** Si el precio del servicio ya incluye IVA. */
    val ivaIncluido: Boolean = true,
) {

    /**
     * Neto en CLP.
     *
     * Con IVA incluido (caso por defecto del catalogo): `precio / 1.19`.
     * Sin IVA incluido: el precio es el neto.
     */
    val neto: Long
        get() = if (ivaIncluido) precio * 100 / 119 else precio

    /**
     * IVA en CLP.
     *
     * Con IVA incluido: `precio - neto`.
     * Sin IVA incluido: el IVA se calcula aparte pero NO se suma al total
     * (el backend cobra `precio`, no `precio + IVA`).
     */
    val iva: Long
        get() = if (ivaIncluido) precio - neto else precio * 19 / 100

    /** Total cobrado. Siempre es [precio]: es lo que cobra el backend. */
    val total: Long get() = precio

    /** Texto del QR que se imprime en el comprobante. */
    val payloadQr: String get() = "csae:consumir:$consumoId"
}

/** Formatea un monto en CLP: `$6.000`. */
fun formatearClp(monto: Long): String {
    val fmt = NumberFormat.getIntegerInstance(Locale("es", "CL"))
    return "$" + fmt.format(monto)
}

/**
 * Convierte un RUT guardado como `12345678-5` al formato Chileano
 * `12.345.678-5`. Si ya viene con puntos, los deja como estan.
 */
fun formatearRut(rut: String): String {
    val limpio = rut.trim()
    if (limpio.isEmpty()) return limpio
    if (limpio.contains('.')) return limpio
    val partes = limpio.split('-')
    if (partes.size != 2) return limpio
    val cuerpo = partes[0]
    val dv = partes[1]
    if (cuerpo.length <= 3) return limpio
    val grupos = cuerpo.reversed().chunked(3).joinToString(".").reversed()
    return "$grupos-$dv"
}
