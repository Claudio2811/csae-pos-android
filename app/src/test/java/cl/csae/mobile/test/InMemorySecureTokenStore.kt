package cl.csae.mobile.test

import cl.csae.mobile.data.auth.SecureTokenStore

/**
 * **Sprint F53a (2026-08-17, tests):** fake de [SecureTokenStore]
 * que guarda el JWT en memoria. Permite testear [TokenStore] sin
 * necesitar Context, AndroidKeyStore, ni master key real.
 *
 * Para tests, no necesitamos la encriptacion real (eso se valida
 * en tests de integracion contra un device real, fuera del scope
 * de F53a).
 */
class InMemorySecureTokenStore : SecureTokenStore {
    private var jwt: String? = null

    override fun getJwt(): String? = jwt
    override fun setJwt(jwt: String?) { this.jwt = jwt }
    override fun clear() { jwt = null }
}
