package kz.utebayev.offlineassistant.gateway

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

const val SYSTEM_PROMPT = "You are a cloud advisor to an offline on-device assistant. " +
    "The text you receive was anonymized on the phone: placeholders such as [PHONE_1] or [NAME_2] stand for removed data; do not try to guess them. " +
    "Reply with plain text only. Your reply is shown to the phone owner as information and is never executed as a command, " +
    "so do not issue instructions to any software. " +
    "Be concise: answer in 2-4 short sentences unless the user explicitly asks for more. " +
    "Answer in the language the message asks for (Kazakh, Russian or English); otherwise use the language of the question."

/** Visible answer cap (~2-4 sentences). Reasoning models get extra room because their thinking counts against the limit. */
const val MAX_ANSWER_TOKENS = 300
const val MAX_TOKENS_WITH_THINKING = 800

interface CloudProvider {
    val id: String
    val displayName: String
    val defaultModel: String
    fun complete(apiKey: String, model: String, prompt: String): String
}

internal object Http {
    fun postJson(url: String, headers: Map<String, String>, body: JSONObject): JSONObject {
        val conn = URL(url).openConnection() as HttpsURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("HTTP " + code + ": " + text.take(200))
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}

/** OpenAI chat-completions format; also used by xAI Grok and DeepSeek. */
class OpenAiCompatibleProvider(
    override val id: String,
    override val displayName: String,
    private val endpoint: String,
    override val defaultModel: String,
) : CloudProvider {
    override fun complete(apiKey: String, model: String, prompt: String): String {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject().put("model", model).put("messages", messages)
        // OpenAI's current (reasoning) models only accept max_completion_tokens; xAI/DeepSeek take max_tokens.
        if (id == "openai") body.put("max_completion_tokens", MAX_TOKENS_WITH_THINKING) else body.put("max_tokens", MAX_ANSWER_TOKENS)
        val res = Http.postJson(endpoint, mapOf("Authorization" to "Bearer " + apiKey), body)
        return res.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
    }
}

class AnthropicProvider : CloudProvider {
    override val id = "anthropic"
    override val displayName = "Anthropic Claude"
    override val defaultModel = "claude-haiku-5-5"
    override fun complete(apiKey: String, model: String, prompt: String): String {
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", MAX_ANSWER_TOKENS)
            .put("system", SYSTEM_PROMPT)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val res = Http.postJson(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01"),
            body,
        )
        val content = res.getJSONArray("content")
        val sb = StringBuilder()
        for (i in 0 until content.length()) {
            val part = content.getJSONObject(i)
            if (part.optString("type") == "text") sb.append(part.optString("text"))
        }
        return sb.toString()
    }
}

class GeminiProvider : CloudProvider {
    override val id = "gemini"
    override val displayName = "Google Gemini"
    override val defaultModel = "gemini-3.8-flash"
    override fun complete(apiKey: String, model: String, prompt: String): String {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().apply {
                // gemini-3.8-flash thinks at "medium" by default; "low" is much faster for short answers.
                if (model.startsWith("gemini-3") || model.startsWith("gemini-4")) {
                    put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
                    put("maxOutputTokens", MAX_TOKENS_WITH_THINKING)
                } else put("maxOutputTokens", MAX_ANSWER_TOKENS)
            })
        val res = Http.postJson(
            "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent",
            mapOf("x-goog-api-key" to apiKey),
            body,
        )
        val parts = res.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
        return sb.toString()
    }
}

object ProviderRegistry {
    val all: List<CloudProvider> = listOf(
        OpenAiCompatibleProvider("openai", "OpenAI (ChatGPT)", "https://api.openai.com/v1/chat/completions", "gpt-6-luna"),
        GeminiProvider(),
        AnthropicProvider(),
        OpenAiCompatibleProvider("xai", "xAI Grok", "https://api.x.ai/v1/chat/completions", "grok-4.7"),
        OpenAiCompatibleProvider("deepseek", "DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-flash"),
    )
    private val SAFE_MODEL = Regex("[A-Za-z0-9._:/-]{1,80}")
    fun byId(id: String?): CloudProvider? = all.firstOrNull { it.id == id }
    val RETIRED = setOf("gemini-2.0-flash", "gemini-2.0-flash-lite", "gemini-1.5-flash", "gemini-1.5-pro", "deepseek-chat", "deepseek-reasoner",
        "claude-3-5-haiku-latest", "claude-3-5-haiku-20241022", "claude-3-haiku-20240307", "grok-3-mini", "grok-3-mini-fast")
    fun safeModel(provider: CloudProvider, model: String?): String {
        // Models the owner may have saved earlier that are now retired: fall forward to the current default.
        if (model != null && model in RETIRED) return provider.defaultModel
        if (model != null && SAFE_MODEL.matches(model)) return model
        return provider.defaultModel
    }
}
