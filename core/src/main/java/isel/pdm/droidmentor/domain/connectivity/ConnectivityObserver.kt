package isel.pdm.droidmentor.domain.connectivity

import kotlinx.coroutines.flow.Flow

/**
 * Observa o estado da ligação à internet do dispositivo.
 */
interface ConnectivityObserver {
    /**
     * Emite `true` quando há internet e `false` quando se perde a ligação.
     * Atualiza automaticamente sempre que o estado da rede muda.
     */
    val isOnline: Flow<Boolean>
}