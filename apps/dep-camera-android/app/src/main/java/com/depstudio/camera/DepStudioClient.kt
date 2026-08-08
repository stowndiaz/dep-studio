package com.depstudio.camera

import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

private const val DEP_STUDIO_BASE_URL = "http://192.168.31.180:3000"

data class StudioPadAction(
    val label: String,
    val commandType: String,
    val sceneName: String? = null,
)

val studioPanelUrl: String = "$DEP_STUDIO_BASE_URL/panel.html"
val studioPreviewUrl: String = "$DEP_STUDIO_BASE_URL/studio-preview.html"
val studioProgramRtspUrl: String = "rtsp://192.168.31.180:8554/obs-preview"

val studioPadActions = listOf(
    StudioPadAction(label = "Ring", commandType = "set-obs-scene", sceneName = "🎥 Camara Ring"),
    StudioPadAction(label = "Fija", commandType = "set-obs-scene", sceneName = "📷 Camara Fija"),
    StudioPadAction(label = "Doble", commandType = "set-obs-scene", sceneName = "🖼️ Camara Doble"),
    StudioPadAction(label = "Comentaristas", commandType = "set-obs-scene", sceneName = "❤️ Camara Comentaristas"),
    StudioPadAction(label = "Entrevista", commandType = "set-obs-scene", sceneName = "🎤 Entrevista"),
    StudioPadAction(label = "Repeticion", commandType = "trigger-replay"),
)

fun sendStudioPadAction(action: StudioPadAction): Result<Unit> = runCatching {
    val connection = (URL("$DEP_STUDIO_BASE_URL/api/command").openConnection() as HttpURLConnection).apply {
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

fun readStudioCurrentScene(): Result<String?> = runCatching {
    val connection = (URL("$DEP_STUDIO_BASE_URL/api/state").openConnection() as HttpURLConnection).apply {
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
