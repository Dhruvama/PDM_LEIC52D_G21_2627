package isel.pdm.droidmentor.domain.chat

/**
 * Valida se uma chave de API do Gemini está correta.
 */
interface ApiKeyValidator {
    /**
     * @throws InvalidApiKeyException se a chave não for válida.
     * @throws NoConnectivityException se não houver internet.
     * @throws RemoteServiceException para outros erros de rede.
     */
    suspend fun validate(apiKey: String)
}