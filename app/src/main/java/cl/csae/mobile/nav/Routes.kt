package cl.csae.mobile.nav

// **Sprint Mobile 2 (2026-08-16):** Rutas de navegacion.
// Sprint 3: agregar /consumos, /sync-status, /config.
//
// **Sprint F52 (2026-08-17, QR scanning):** ruta /qr-scan para que
// el operador del POS pueda escanear el QR del PIN del comensal
// (en vez de tipear el RUT a mano en pantalla tactil).
//
// **Port a csae-cloud (2026-10-22):** desaparecen las rutas de sucursal
// (/cambiar-sucursal) y de dispositivo (/seleccionar-dispositivo): csae-cloud
// no tiene sucursales ni registro de dispositivos (el casino sale del claim
// `casino_id` del token y el dispositivo es un UUID local).
object Routes {
    const val LOGIN = "login"
    const val HOME = "home"

    // Pantallas del bottom-nav del Home.
    const val COMENSALES = "home/comensales"
    const val TICKETS = "home/tickets"
    // const val SERVICIOS = "home/servicios"
    // const val CONFIG = "home/config"

    // **F52:** pantalla del scanner QR. Se accede desde el boton
    // "Escanear QR" en ComensalesScreen/TicketsScreen. Al detectar un QR
    // valido (csae:comensal:RUT) navega al POS con el RUT pre-llenado; al
    // detectar un QR de consumo (csae:consumir:<id>) navega a la pantalla
    // de validar/cobrar.
    const val QR_SCAN = "qr-scan"

    // **F73 (2026-08-25):** pantalla fullscreen del Totem (kiosko). El
    // comensal se autentica con RUT + PIN contra /portal-api/kiosko/* y
    // elige un servicio de los suyos. Sin back button (kiosk mode).
    const val TOTEM = "totem"

    // **F74a (2026-08-25):** login del operador del Totem (kiosko).
    // El operador (rol=totem) ingresa su email/usuario + contrasena para
    // "abrir el turno del kiosko". El Totem queda bloqueado hasta que se
    // loguea un operador autorizado.
    const val OPERATOR_LOGIN = "operator-login"

    // **Port a csae-cloud (2026-10-22):** pantalla de validacion/cobro del
    // CONSUMO (el "ticket"). Ya no hay qrToken opaco: el argumento es el
    // `id` del consumo: `ticket-consume/{consumoId}`.
    const val TICKET_CONSUME = "ticket-consume/{consumoId}"
    fun ticketConsume(consumoId: String) = "ticket-consume/$consumoId"
}
