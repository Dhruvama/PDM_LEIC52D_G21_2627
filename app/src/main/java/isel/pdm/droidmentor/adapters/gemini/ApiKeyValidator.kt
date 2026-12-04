package isel.pdm.droidmentor.adapters.gemini

import isel.pdm.droidmentor.domain.chat.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException

/**
 * [ApiKeyValidator] that checks a Gemini API key against the Gemini REST API itself.
 *
 * The key is validated by listing the available models (`GET models`), a cheap request that
 * consumes no generation quota and only succeeds when the key is accepted by Gemini. The
 * response's body is ignored: completing without an exception means the key is valid.
 *
 * All HTTP and failure translation is delegated to [GeminiApi], so this class holds no
 * networking logic of its own.
 *
 * @property api The shared client for the Gemini REST API, received by constructor.
 */
class ApiKeyValidator(
    private val api: GeminiApi,
) : ApiKeyValidator {

    /**
     * Validates [apiKey] by sending it to Gemini in a request that lists the available models.
     * A key that cannot be valid (see `ApiKeyRules`) is rejected without any request being sent.
     *
     * @param apiKey The API key to validate.
     * @throws InvalidApiKeyException If the key is malformed or rejected by Gemini.
     * @throws NoConnectivityException If Gemini could not be reached.
     * @throws RemoteServiceException For any other failure (timeout, rate limit, server error...).
     */
    override suspend fun validate(apiKey: String) {
        api.get("models", apiKey)
    }
}