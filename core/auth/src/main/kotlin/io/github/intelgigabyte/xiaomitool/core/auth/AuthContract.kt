package io.github.intelgigabyte.xiaomitool.core.auth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Authentication state observed by the root navigation gate.
 *
 * NOTE: Account authentication is intentionally deferred (BuildConfig.AUTH_REQUIRED = false).
 * Future implementations must NOT rely on Firebase / Google Sign-In as a hard dependency because
 * Chinese-ROM devices lack GMS and Google services are blocked in mainland China.
 */
sealed interface AuthState {
    data object Bypassed : AuthState
    data object Unauthenticated : AuthState
    data class Authenticated(val userId: String, val displayName: String) : AuthState
}

/**
 * Abstraction for account storage / session operations (stubbed for future implementation).
 */
interface AuthRepository {
    val authState: StateFlow<AuthState>
    suspend fun signIn(identifier: String, secret: String): Result<AuthState.Authenticated>
    suspend fun signOut()
}

/**
 * Navigation gate evaluated before entering the main app content.
 */
interface AuthGate {
    val isRequired: Boolean
    val authState: Flow<AuthState>
    fun canEnterMainApp(state: AuthState): Boolean
}

@Singleton
class NoOpAuthRepository @Inject constructor() : AuthRepository {
    private val _authState = MutableStateFlow<AuthState>(AuthState.Bypassed)
    override val authState: StateFlow<AuthState> = _authState.asStateFlow()

    override suspend fun signIn(identifier: String, secret: String): Result<AuthState.Authenticated> {
        return Result.failure(UnsupportedOperationException("Account authentication is not enabled yet."))
    }

    override suspend fun signOut() {
        _authState.value = AuthState.Bypassed
    }
}

@Singleton
class NoOpAuthGate @Inject constructor(
    private val repository: AuthRepository,
) : AuthGate {
    override val isRequired: Boolean = false
    override val authState: Flow<AuthState> = repository.authState
    override fun canEnterMainApp(state: AuthState): Boolean = true
}
