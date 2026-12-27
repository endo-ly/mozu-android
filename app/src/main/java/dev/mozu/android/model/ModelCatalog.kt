package dev.mozu.android.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class ModelKind { ASR, TTS }

data class ModelFile(
    val role: String,
    val name: String,
    /** null の間は未公開で、手動配置だけに対応する。 */
    val url: String?,
    val size: Long,
    val sha256: String
)

data class ModelSpec(
    val id: String,
    val kind: ModelKind,
    val backend: String,
    val name: String,
    val description: String,
    val languages: List<String>,
    val license: String,
    val sourceUrl: String,
    /** models/ からの相対パス。 */
    val dir: String,
    val files: List<ModelFile>
) {
    val totalBytes: Long get() = files.sumOf { it.size }
    val isDownloadable: Boolean get() = files.all { it.url != null }

    fun fileName(role: String): String =
        files.firstOrNull { it.role == role }?.name
            ?: throw IllegalStateException("$id に $role のファイル定義がありません")
}

/** 対応モデルの一覧（assets/model_catalog.json）。モデルの追加はこの JSON への追記で行う。 */
object ModelCatalog {
    private const val ASSET_NAME = "model_catalog.json"

    @Volatile
    private var cached: List<ModelSpec>? = null

    fun models(context: Context): List<ModelSpec> = cached ?: synchronized(this) {
        cached ?: parse(
            context.applicationContext.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        ).also { cached = it }
    }

    fun models(context: Context, kind: ModelKind): List<ModelSpec> =
        models(context).filter { it.kind == kind }

    fun find(context: Context, id: String): ModelSpec? = models(context).firstOrNull { it.id == id }

    fun parse(json: String): List<ModelSpec> =
        JSONObject(json).getJSONArray("models").objects().map { m ->
            ModelSpec(
                id = m.getString("id"),
                kind = ModelKind.valueOf(m.getString("kind").uppercase()),
                backend = m.getString("backend"),
                name = m.getString("name"),
                description = m.getString("description"),
                languages = m.getJSONArray("languages").let { a -> List(a.length()) { a.getString(it) } },
                license = m.getString("license"),
                sourceUrl = m.getString("sourceUrl"),
                dir = m.getString("dir"),
                files = m.getJSONArray("files").objects().map { f ->
                    ModelFile(
                        role = f.getString("role"),
                        name = f.getString("name"),
                        url = if (f.has("url")) f.getString("url") else null,
                        size = f.getLong("size"),
                        sha256 = f.getString("sha256")
                    )
                }
            )
        }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
}
