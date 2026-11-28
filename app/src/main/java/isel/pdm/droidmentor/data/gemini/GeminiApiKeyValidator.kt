package isel.pdm.droidmentor.data.gemini

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpStatusCode
import isel.pdm.droidmentor.domain.chat.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.ServiceUnavailableException
import isel.pdm.droidmentor.domain.chat.UnexpectedServiceException
import java.io.IOException

class GeminiApiKeyValidator(
    private val client: HttpClient
) : ApiKeyValidator {

    override suspend fun validate(apiKey: String) {
        if (apiKey.isBlank()) {
            throw InvalidApiKeyException("A chave não pode estar vazia.")
        }

        try {
            val response = client.get("https://generativelanguage.googleapis.com/v1beta/models") {
                header("x-goog-api-key", apiKey)
            }

            when (response.status) {
                HttpStatusCode.OK -> return
                HttpStatusCode.Forbidden, HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized -> {
                    throw InvalidApiKeyException("A API rejeitou a chave (HTTP ${response.status.value}).")
                }
                HttpStatusCode.ServiceUnavailable, HttpStatusCode.BadGateway -> {
                    throw ServiceUnavailableException("Serviço do Gemini em baixo.")
                }
                else -> {
                    throw UnexpectedServiceException("Erro desconhecido na validação: ${response.status.value}")
                }
            }
        } catch (e: IOException) {
            // Se falhar a rede (IOException) ao invés da resposta HTTP,
            // assumimos que não se conseguiu contactar o serviço.
            throw ServiceUnavailableException("Falha na rede ao contactar o Gemini.")
        }
    }
}