package cl.csae.mobile.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * **Port a csae-cloud (2026-10-21):** reloj del NEGOCIO en Chile.
 *
 * La regla central del producto es "un comensal, un servicio por dia" y se
 * cuenta por dia natural **de Chile**, no por dia UTC. El backend lo hace
 * en `src/lib/fecha.ts` (`businessDayCL`) y la app tiene que hacer lo
 * mismo: si la app contara en UTC, entre las 21:00 y las 24:00 hora de
 * Chile la app creeria que ya es otro dia y dejaria pedir el mismo servicio
 * dos veces (el backend igual lo rechaza, pero la app mostraría un error
 * confuso).
 *
 * ## OJO con el tzdata de Windows
 *
 * El `tzdata` de Windows para Chile esta desactualizado (responde UTC-5).
 * Android usa la base de datos IANA de la plataforma, que si esta al dia,
 * asi que `ZoneId.of("America/Santiago")` es correcto en el telefono. Lo
 * que NO hay que hacer es calcular el offset a mano.
 */
object NegocioClock {
    /** Zona horaria del negocio. */
    val ZONA: ZoneId = ZoneId.of("America/Santiago")

    /**
     * Dia de negocio: 'YYYY-MM-DD' en hora de Chile.
     */
    fun diaDeNegocio(ahora: Instant = Instant.now()): String =
        LocalDate.ofInstant(ahora, ZONA).toString()

    /**
     * Instante en UTC con 'Z': '2026-10-21T15:30:00Z'.
     *
     * Se manda al backend con 'Z' a proposito: el backend detecta el sufijo
     * y lo convierte a hora de Chile (`parseFechaCliente`). Si mandamos la
     * hora local SIN zona, el backend la interpretaria como Chile (que es
     * lo correcto), pero con 'Z' no hay ambiguedad possible.
     */
    fun instanteUtc(ahora: Instant = Instant.now()): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(ZoneOffset.UTC)
            .format(ahora)
}
