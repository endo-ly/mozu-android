package dev.mozu.android.model

import java.io.File

/** 対応モデルの一覧と、端末内のモデルファイルの場所や有無を扱う。 */
class ModelStore(private val root: File, val catalog: List<ModelSpec>) {
    /** 声や、カタログにない手動配置のモデルも置く場所。 */
    val ttsDir = File(root, "tts")

    fun find(id: String): ModelSpec? = catalog.firstOrNull { it.id == id }

    fun dir(spec: ModelSpec): File = File(root, spec.dir)

    /** ダウンロード中のファイルは別名なので、全ファイルがあれば検証まで済んでいる。 */
    fun isInstalled(spec: ModelSpec): Boolean = spec.files.all { File(dir(spec), it.name).isFile }

    fun installed(kind: ModelKind): List<ModelSpec> = catalog.filter {
        it.kind == kind &&
            isInstalled(it)
    }

    /** 定義されたファイルだけを消す。同じフォルダーの声や他のモデルには触れない。 */
    fun delete(spec: ModelSpec): Boolean = spec.files
        .map { File(dir(spec), it.name) }
        .flatMap { listOf(it, FileDownloader.partFile(it)) }
        .filter { it.exists() }
        .map { it.delete() }
        .all { it }
}
