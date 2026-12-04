package com.aerospring.arworld.feature.arbc.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.net.HttpURLConnection
import java.net.URL

/** Одна реплика диалога — "user" или "assistant". Используется и как элемент истории
 *  в запросе к серверу, и как модель для UI-ленты сообщений (ArBcAiChatDialog),
 *  чтобы не дублировать одинаковую по смыслу структуру в двух местах. */
@Serializable
data class ArBcAiChatTurn(val role: String, val content: String)

/** Действие, которое ассистент просит выполнить приложение (перейти на сайт,
 *  позвонить, открыть письмо) — распарсено и провалидировано уже на сервере,
 *  здесь просто структура для выполнения. type — "open_url"/"call_phone"/
 *  "compose_email"; остальные поля заполнены в зависимости от типа. */
@Serializable
data class ArBcAiAction(
    val type: String,
    val url: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val subject: String? = null
)

@Serializable
private data class AiChatRequestBody(
    val message: String,
    val history: List<ArBcAiChatTurn> = emptyList()
)

@Serializable
private data class AiChatResponseBody(val reply: String, val action: ArBcAiAction? = null)

sealed class ArBcAiChatResult {
    data class Success(val reply: String, val action: ArBcAiAction?) : ArBcAiChatResult()
    data class Error(val message: String) : ArBcAiChatResult()
}

/** Тянет ответ ИИ-помощника с того же сервера, что и scene.json (POST /ai/{clientId}/chat).
 *  По аналогии с ArBcRepository — простым HttpURLConnection, без сторонних HTTP-библиотек.
 *
 *  history — все предыдущие реплики диалога (без нового [message], его сервер добавит
 *  сам последним) — без этого LLM отвечал бы на каждое сообщение "с чистого листа",
 *  не помня, что было сказано раньше в этом же разговоре. */
object ArBcAiRepository {
    private const val BASE_URL = "https://services.ar-to-business.ru"

    suspend fun chat(
        context: android.content.Context,
        clientId: String,
        message: String,
        history: List<ArBcAiChatTurn> = emptyList()
    ): ArBcAiChatResult =
        withContext(Dispatchers.IO) {
            try {
                val connection = URL("$BASE_URL/ai/native/$clientId/chat")
                    .openConnection() as HttpURLConnection
                com.aerospring.arworld.core.data.network.AssistantConsent.authorize(context, connection)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.connectTimeout = 10_000
                connection.readTimeout = 35_000 // LLM-ответ может занять несколько секунд

                val requestJson = arBcJson.encodeToString(
                    AiChatRequestBody(message = message, history = history)
                )
                connection.outputStream.use { it.write(requestJson.toByteArray(Charsets.UTF_8)) }

                val responseCode = connection.responseCode
                if (responseCode != 200) {
                    val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }
                    return@withContext ArBcAiChatResult.Error(
                        "Сервер ответил $responseCode${errorBody?.let { ": $it" } ?: ""}"
                    )
                }

                val raw = connection.inputStream.bufferedReader().use { it.readText() }
                val parsed = arBcJson.decodeFromString(AiChatResponseBody.serializer(), raw)
                ArBcAiChatResult.Success(parsed.reply, parsed.action)
            } catch (e: Exception) {
                ArBcAiChatResult.Error(e.message ?: "Ошибка обращения к ИИ-помощнику")
            }
        }
}