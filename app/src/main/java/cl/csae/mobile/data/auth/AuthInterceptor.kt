package cl.csae.mobile.data.auth

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

// **Sprint F48g (2026-08-17, mobile multi-sucursal):** el
// AuthInterceptor de Sprint Mobile 1 era un no-op (ver pitfall #331).
// Eso significaba que el token guardado en TokenStore NUNCA se
// adjuntaba a los requests, por lo que todas las llamadas
// autenticadas al backend (incluyendo /me, /comensales, /cambiar-
// sucursal) respondian 401. El operador veia "Sin comensales" o
// "Sin resultados" aunque el login fuera exitoso.
//
// Esta clase inyecta TokenStore, lee el JWT en cada request y lo
// adjunta como `Authorization: Bearer <token>`. Si no hay token
// guardado (ej: durante el login antes de la respuesta), simplemente
// pasa la request tal cual.
//
// Por que runBlocking y no Flow.first()?
//   - OkHttp interceptors son sincronos (call.proceed() es bloqueante).
//   - runBlocking dentro de un interceptor es el patron estandar
//     de Retrofit + DataStore. El costo es despreciable (DataStore
//     lee de cache en memoria una vez inicializado).
@Singleton
class AuthInterceptor @Inject constructor(
    private val tokenStore: TokenStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.header("Authorization") != null) {
            // Si el caller ya puso el header, no lo pisamos.
            return chain.proceed(original)
        }
        val token = runBlocking { tokenStore.getToken() }
        val req = if (!token.isNullOrBlank()) {
            original.newBuilder()
                .addHeader("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(req)
    }
}
