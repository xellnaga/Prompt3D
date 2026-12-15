package com.prompt3d.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.TimeUnit

data class GenerateRequest(
    val prompt: String,
    val history: List<String>,
    val previousModelPath: String?
)

sealed class GenerateResult {
    data class Success(
        val file: File?,
        val note: String,
        val thumbnail: File? = null
    ) : GenerateResult()
    data class Failure(val message: String) : GenerateResult()
}

interface ModelGenerator {
    suspend fun generate(req: GenerateRequest): GenerateResult
}

fun modelsDir(context: Context): File =
    File(context.filesDir, "models").apply { mkdirs() }

/**
 * 데모 생성기. 브리지/API 키가 없을 때 앱 동작을 확인할 수 있게 한다.
 * 첫 프롬프트에는 앱에 내장된 오리 STL을 사용하고,
 * 이후 프롬프트의 키워드(크게/작게/높게/납작하게/넓게/리셋)에 따라 변형한다.
 */
class DemoGenerator(private val context: Context) : ModelGenerator {

    override suspend fun generate(req: GenerateRequest): GenerateResult =
        withContext(Dispatchers.IO) {
            try {
                val dir = modelsDir(context)
                val out = File(dir, "model_${System.currentTimeMillis()}.stl")
                val p = req.prompt.lowercase()
                val reset = p.contains("리셋") ||
                    p.contains("reset") ||
                    p.contains("새로")
                val previous = req.previousModelPath
                    ?.let { File(it) }
                    ?.takeIf { it.exists() }

                val tris = if (previous == null || reset) {
                    val tmp = File(dir, "base_tmp.stl")
                    context.assets.open("sample_duck.stl").use { input ->
                        tmp.outputStream().use { input.copyTo(it) }
                    }
                    Stl.read(tmp).also { tmp.delete() }
                } else {
                    Stl.read(previous)
                }

                var sx = 1f
                var sy = 1f
                var sz = 1f
                when {
                    p.contains("크게") || p.contains("bigger") || p.contains("larger") -> {
                        sx = 1.25f; sy = 1.25f; sz = 1.25f
                    }
                    p.contains("작게") || p.contains("smaller") -> {
                        sx = 0.8f; sy = 0.8f; sz = 0.8f
                    }
                    p.contains("높게") || p.contains("길게") || p.contains("taller") -> sz = 1.25f
                    p.contains("납작") || p.contains("flatter") -> sz = 0.8f
                    p.contains("넓게") || p.contains("wider") -> sy = 1.25f
                }
                Stl.write(out, Stl.transform(tris, sx, sy, sz))
                GenerateResult.Success(
                    out,
                    "데모 모드입니다. 브리지를 실행하고 설정에서 CoralBricks API 키를 입력하면 " +
                        "Claude + Blender MCP로 실제 생성합니다."
                )
            } catch (e: Exception) {
                GenerateResult.Failure("데모 생성 실패: ${e.message}")
            }
        }
}

/**
 * 로컬 브리지(Claude Code + Blender MCP)를 통해 모델을 생성/수정한다.
 * 브리지가 Claude Code를 CoralBricks API로 실행하므로 앱은 키만 전달한다.
 */
class BridgeGenerator(
    private val context: Context,
    private val settings: ApiSettings,
    private val sessionId: String
) : ModelGenerator {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // 모델 생성 최대 30분 + 썸네일 생성 최대 7분을 모두 기다린다.
        .readTimeout(2400, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun generate(req: GenerateRequest): GenerateResult =
        withContext(Dispatchers.IO) {
            try {
                val url = settings.bridgeUrl.trimEnd('/') + "/chat"
                val payload = buildJsonObject {
                    put("prompt", req.prompt)
                    put("session_id", sessionId)
                    put("api_key", settings.apiKey)
                    put("model", settings.model)
                }.toString()

                val request = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext GenerateResult.Failure(
                            "브리지 오류 ${resp.code}: ${body.take(300)}"
                        )
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val reply = obj["reply"]?.jsonPrimitive?.content
                        ?: "응답을 받지 못했습니다."
                    val isError = obj["error"]?.jsonPrimitive?.booleanOrNull ?: false
                    if (isError) {
                        return@withContext GenerateResult.Failure(reply)
                    }
                    val modelPath = obj["model_url"]?.jsonPrimitive?.content
                    if (modelPath.isNullOrBlank()) {
                        GenerateResult.Success(null, reply)
                    } else {
                        val stamp = System.currentTimeMillis()
                        val modelUrl = settings.bridgeUrl.trimEnd('/') + modelPath
                        val out = File(modelsDir(context), "model_$stamp.stl")
                        downloadTo(modelUrl, out)

                        var thumbnail: File? = null
                        val thumbPath = obj["thumbnail_url"]?.jsonPrimitive?.content
                        if (!thumbPath.isNullOrBlank()) {
                            val thumbFile = File(modelsDir(context), "thumb_$stamp.png")
                            downloadTo(settings.bridgeUrl.trimEnd('/') + thumbPath, thumbFile)
                            thumbnail = thumbFile
                        }
                        GenerateResult.Success(out, reply, thumbnail)
                    }
                }
            } catch (e: Exception) {
                GenerateResult.Failure(
                    "브리지 호출 실패: ${e.message}\n" +
                        "Termux/proot에서 bridge.py가 실행 중인지 확인하세요."
                )
            }
        }

    private fun downloadTo(url: String, out: File) {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw RuntimeException("모델 다운로드 실패 ${resp.code}")
            }
            resp.body!!.byteStream().use { input ->
                out.outputStream().use { input.copyTo(it) }
            }
        }
    }
}