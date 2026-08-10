package com.depstudio.camera

import android.content.Context
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.json.JSONObject

data class DepStudioConfig(
    val host: String = BuildConfig.DEP_STUDIO_HOST,
    val panelPort: Int = 3000,
    val srtPort: Int = 8890,
    val rtspPort: Int = 8554,
) {
    val panelBaseUrl: String = "http://$host:$panelPort"
    val panelUrl: String = "$panelBaseUrl/panel.html"
    val studioPreviewUrl: String = "$panelBaseUrl/studio-preview.html"
    val programRtspUrl: String = "rtsp://$host:$rtspPort/obs-preview"
    val cameraSrtPublishUrl: String = "srt://$host:$srtPort?streamid=publish:dep-camera-1&latency=50000"
}

data class StudioPadAction(
    val label: String,
    val commandType: String,
    val sceneName: String? = null,
)

val studioPadActions = listOf(
    StudioPadAction(label = "Ring", commandType = "set-obs-scene", sceneName = "🎥 Camara Ring"),
    StudioPadAction(label = "Fija", commandType = "set-obs-scene", sceneName = "📷 Camara Fija"),
    StudioPadAction(label = "Doble", commandType = "set-obs-scene", sceneName = "🖼️ Camara Doble"),
    StudioPadAction(label = "Comentaristas", commandType = "set-obs-scene", sceneName = "❤️ Camara Comentaristas"),
    StudioPadAction(label = "Entrevista", commandType = "set-obs-scene", sceneName = "🎤 Entrevista"),
    StudioPadAction(label = "Repeticion", commandType = "trigger-replay"),
)

fun loadDepStudioConfig(context: Context): DepStudioConfig {
    val prefs = context.getSharedPreferences("dep-studio", Context.MODE_PRIVATE)
    return DepStudioConfig(
        host = prefs.getString("host", BuildConfig.DEP_STUDIO_HOST) ?: BuildConfig.DEP_STUDIO_HOST,
        panelPort = prefs.getInt("panelPort", 3000),
        srtPort = prefs.getInt("srtPort", 8890),
        rtspPort = prefs.getInt("rtspPort", 8554),
    )
}

fun saveDepStudioConfig(context: Context, config: DepStudioConfig) {
    context.getSharedPreferences("dep-studio", Context.MODE_PRIVATE)
        .edit()
        .putString("host", config.host)
        .putInt("panelPort", config.panelPort)
        .putInt("srtPort", config.srtPort)
        .putInt("rtspPort", config.rtspPort)
        .apply()
}

fun parseDepStudioQr(rawValue: String): Result<DepStudioConfig> = runCatching {
    val trimmed = rawValue.trim()
    if (trimmed.startsWith("{")) {
        val json = JSONObject(trimmed)
        val type = json.optString("type", "dep-studio-session")
        if (type != "dep-studio-session") {
            error("QR no es de DEP Studio.")
        }
        val host = json.optString("host").takeIf { it.isNotBlank() } ?: error("QR sin host.")
        return@runCatching DepStudioConfig(
            host = cleanHost(host),
            panelPort = json.optInt("panelPort", 3000),
            srtPort = json.optInt("srtPort", 8890),
            rtspPort = json.optInt("rtspPort", 8554),
        )
    }

    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        val uri = URI(trimmed)
        return@runCatching DepStudioConfig(
            host = cleanHost(uri.host ?: error("URL sin host.")),
            panelPort = if (uri.port > 0) uri.port else 3000,
        )
    }

    DepStudioConfig(host = cleanHost(trimmed))
}

fun sendStudioPadAction(config: DepStudioConfig, action: StudioPadAction): Result<Unit> = runCatching {
    val connection = (URL("${config.panelBaseUrl}/api/command").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 1200
        readTimeout = 1800
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }

    val payload = action.sceneName?.let { sceneName ->
        """"payload":{"sceneName":"${sceneName.escapeJson()}"}"""
    } ?: """"payload":{}"""
    val body = """{"type":"${action.commandType.escapeJson()}",$payload}"""

    OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
        writer.write(body)
    }

    val code = connection.responseCode
    connection.disconnect()
    if (code !in 200..299) {
        error("DEP Studio respondio HTTP $code")
    }
}

fun readStudioCurrentScene(config: DepStudioConfig): Result<String?> = runCatching {
    val connection = (URL("${config.panelBaseUrl}/api/state").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 900
        readTimeout = 1200
    }

    val code = connection.responseCode
    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    connection.disconnect()

    if (code !in 200..299) {
        error("DEP Studio respondio HTTP $code")
    }

    JSONObject(body)
        .optJSONObject("state")
        ?.optJSONObject("obs")
        ?.optString("currentScene")
        ?.takeIf { it.isNotBlank() }
}

private fun cleanHost(host: String): String {
    val cleaned = host
        .trim()
        .removePrefix("http://")
        .removePrefix("https://")
        .substringBefore("/")
        .substringBefore(":")

    require(cleaned.matches(Regex("[A-Za-z0-9.-]+"))) {
        "Host invalido."
    }
    return cleaned
}

private fun String.escapeJson(): String =
    buildString {
        this@escapeJson.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(char)
            }
        }
    }
