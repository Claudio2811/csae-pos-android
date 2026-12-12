package cl.csae.mobile.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.auth.AuthRepository
import cl.csae.mobile.data.auth.TokenStore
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

// **Sprint Mobile 1 (2026-08-16):** LoginViewModel.
// Estado: idle | loading | error(message).
// Expone isLoggedIn (Flow) para que el NavGraph decida el start.
//
// **Port a csae-cloud (2026-10-22):** el login es UNIFICADO y acepta
// `identifier` (email O username). Si el backend responde `user_type=empresa`,
// el AuthRepository ya devuelve un failure con el mensaje explicativo y se
// muestra tal cual.
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val tokenStore: TokenStore,
) : ViewModel() {

    sealed interface UiState {
        data object Idle : UiState
        data object Loading : UiState
        data class Error(val message: String) : UiState
        data object Success : UiState
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** true cuando el backend pidio el codigo de 2FA: la UI muestra el campo. */
    private val _requiere2fa = MutableStateFlow(false)
    val requiere2fa: StateFlow<Boolean> = _requiere2fa.asStateFlow()

    val isLoggedIn: StateFlow<Boolean?> = tokenStore.tokenFlow
        .map { token -> !token.isNullOrEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun login(identifier: String, password: String, totp: String = "") {
        if (_uiState.value is UiState.Loading) return
        if (identifier.isBlank() || password.isBlank()) {
            _uiState.value = UiState.Error("Usuario y contrasena son requeridos")
            return
        }
        _uiState.value = UiState.Loading
        viewModelScope.launch {
            authRepository.login(identifier.trim(), password, totp)
                .onSuccess {
                    _requiere2fa.value = false
                    _uiState.value = UiState.Success
                }
                .onFailure { ex ->
                    // El backend responde 401 con code TOTP_REQUIRED cuando la
                    // cuenta tiene 2FA y falta (o esta mal) el codigo.
                    val api = cl.csae.mobile.data.api.ApiErrorExtractor.extractTyped(ex)
                    if (api.title == "TOTP_REQUIRED") _requiere2fa.value = true
                    _uiState.value = UiState.Error(mensajeDeError(ex))
                }
        }
    }

    fun clearError() {
        if (_uiState.value is UiState.Error) _uiState.value = UiState.Idle
    }

    /**
     * **Port a csae-cloud (2026-10-22):** mensaje para el operador.
     *
     * Los errores HTTP de csae-cloud llegan como `{error:{code,message}}` y se
     * muestran como "titulo: detalle". Los errores locales (por ejemplo, la
     * cuenta de empresa cliente que rechaza el AuthRepository) NO tienen
     * codigo HTTP: se muestra el mensaje tal cual.
     */
    private fun mensajeDeError(ex: Throwable): String = cl.csae.mobile.ui.common.mensajeDeError(ex)
}
