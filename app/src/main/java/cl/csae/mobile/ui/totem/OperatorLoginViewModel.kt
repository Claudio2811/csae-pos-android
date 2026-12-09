package cl.csae.mobile.ui.totem

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.auth.AuthApi
import cl.csae.mobile.data.auth.LoginRequest
import cl.csae.mobile.data.auth.TotemOperatorSession
import cl.csae.mobile.ui.common.mensajeDeError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// **F74a (2026-08-25):** OperatorLoginViewModel.
// Loguea al operador del kiosko Totem usando el mismo endpoint
// /api/v1/auth/login pero guardando el JWT en TotemOperatorSession
// (separado del TokenStore del operador POS).
//
// **Port a csae-cloud (2026-10-22):**
//  - el login es unificado y acepta `identifier` (email O username),
//  - el rol viaja en `user.rol` (ya no existe `OperadorTotem`: el rol es
//    `totem`),
//  - `user_type=empresa` no puede operar el kiosco.
//
// NO se usa `AuthRepository.login` a proposito: ese metodo escribe en el
// `TokenStore` del operador POS y pisaria la sesion de la caja.
@HiltViewModel
class OperatorLoginViewModel @Inject constructor(
    private val authApi: AuthApi,
    private val totemSession: TotemOperatorSession,
) : ViewModel() {

    sealed interface UiState {
        data object Idle : UiState
        data object Loading : UiState
        data class Error(val message: String) : UiState
        data object Success : UiState
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    val isLoggedIn: StateFlow<Boolean?> = totemSession.tokenFlow
        .map { token -> !token.isNullOrEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun login(identifier: String, password: String) {
        if (_uiState.value is UiState.Loading) return
        if (identifier.isBlank() || password.isBlank()) {
            _uiState.value = UiState.Error("Usuario y contrasena son requeridos")
            return
        }
        _uiState.value = UiState.Loading
        viewModelScope.launch {
            runCatching {
                val response = authApi.login(LoginRequest(identifier.trim(), password))

                // Una cuenta de empresa cliente no tiene acceso a /api/v1/*.
                if (response.userType == "empresa") {
                    throw IllegalStateException(
                        "Esta cuenta es de empresa cliente. Ingresa con una cuenta de operador del casino.",
                    )
                }

                // **Port a csae-cloud:** el rol viaja en `user.rol`.
                val rol = response.user?.rol
                if (rol !in ROLES_TOTEM) {
                    throw IllegalStateException(
                        "Esta cuenta no esta autorizada para operar el kiosco Totem",
                    )
                }

                totemSession.save(
                    jwt = response.token,
                    email = response.user?.email ?: identifier.trim(),
                    rol = rol,
                    operadorId = response.user?.id,
                )
                response
            }
                .onSuccess { _uiState.value = UiState.Success }
                .onFailure { ex -> _uiState.value = UiState.Error(mensajeDeError(ex)) }
        }
    }

    fun logout() {
        viewModelScope.launch { totemSession.clear() }
    }

    fun clearError() {
        if (_uiState.value is UiState.Error) _uiState.value = UiState.Idle
    }

    companion object {
        /**
         * Roles de csae-cloud autorizados a abrir el kiosko: el operador del
         * totem (`totem`) y los administradores del casino (que tambien
         * supervisan el turno del kiosco).
         */
        private val ROLES_TOTEM = setOf("totem", "admin_casino", "super_admin")
    }
}
