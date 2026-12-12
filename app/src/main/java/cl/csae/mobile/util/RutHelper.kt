package cl.csae.mobile.util

// **F74b (2026-08-25):** Helpers compartidos para RUTs chilenos.
// MUST be byte-equivalent con RutHelper.cs del backend.
//
// **Regla del PIN del comensal (F74b):**
// El PIN que el comensal tipea en el kiosko Totem se DERIVA del RUT:
// son los ultimos 4 digitos de la parte numerica del RUT, ANTES del DV.
//
// Ejemplos:
//  - RUT "12.345.678-5" -> body "12345678" -> PIN "5678"
//  - RUT "11000001-4"  -> body "11000001" -> PIN "0001"
//  - RUT "1-9"         -> body "1"       -> PIN "0001" (pad con ceros)
//
// El cliente usa esto SOLO para auto-sugerir el PIN en la UI (el
// comensal solo confirma). OJO: el server NO recomputa el PIN: valida contra
// `comensal.pin_hash` (PBKDF2). Si el PIN de la base no es el derivado del
// RUT, la sugerencia no sirve (por eso el seed y la migracion de PINs tienen
// que usar esta misma regla).
object RutHelper {

    /** Canoniza un RUT removiendo puntos, guion, espacios y dejando
     *  en mayuscula. NO valida formato. */
    fun canonizar(rut: String): String =
        rut.trim().replace(".", "").replace("-", "").replace(" ", "").uppercase()

    /**
     * **Port a csae-cloud (2026-10-21):** canoniza un RUT al formato que
     * USA csae-cloud: sin puntos, con guion antes del DV, en mayusculas.
     *
     * Ojo: [canonizar] (sin guion) es lo que usa [computePin] y lo que
     * espera el backend Azure. csae-cloud compara el RUT LITERAL contra la
     * columna `comensal.rut`, que se guarda canonico CON guion
     * ("12345678-5"). Consultar con "123456785" no encuentra nada.
     */
    fun canonizarConDv(rut: String): String {
        val limpio = rut.trim().replace(".", "").replace(" ", "").uppercase()
        val guion = limpio.lastIndexOf('-')
        if (guion < 0) {
            // Sin guion ("123456785"): el backend compara el RUT LITERAL contra
            // `comensal.rut`, que se guarda canonico CON guion. Sin insertarlo,
            // el operador que tipea el RUT sin guion recibe "Comensal no
            // encontrado" aunque exista.
            if (limpio.length >= 2 &&
                limpio.dropLast(1).all { it.isDigit() } &&
                (limpio.last().isDigit() || limpio.last() == 'K')
            ) {
                return limpio.dropLast(1) + "-" + limpio.last()
            }
            return limpio
        }
        if (guion < 1) return limpio
        val cuerpo = limpio.substring(0, guion)
        val dv = limpio.substring(guion + 1)
        if (cuerpo.isEmpty() || dv.isEmpty()) return limpio
        if (!cuerpo.all { it.isDigit() }) return limpio
        if (dv.length != 1 || !(dv[0].isDigit() || dv[0] == 'K')) return limpio
        return "$cuerpo-$dv"
    }

    /** Calcula el PIN derivado del RUT: ultimos 4 digitos del cuerpo
     *  numerico (antes del DV), con pad-left de ceros si es mas corto. */
    fun computePin(rut: String): String {
        val canonico = canonizar(rut)
        if (canonico.length < 2) return "0000"
        // Tomar todo menos el ultimo caracter (DV).
        val body = canonico.dropLast(1)
        // Filtrar solo digitos por si viene con basura.
        val soloDigitos = body.filter { it.isDigit() }
        if (soloDigitos.isEmpty()) return "0000"
        if (soloDigitos.length <= 4) return soloDigitos.padStart(4, '0')
        return soloDigitos.takeLast(4)
    }
}
