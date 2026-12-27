package dev.mozu.android.model

import android.content.Context
import java.io.File

/** 端末内のモデルファイルの場所と有無を扱う。 */
object ModelStore {
    fun root(context: Context): File =
        File(context.applicationContext.getExternalFilesDir(null), "models")

    fun dir(context: Context, spec: ModelSpec): File = File(root(context), spec.dir)

    fun isInstalled(context: Context, spec: ModelSpec): Boolean = isInstalled(root(context), spec)

    /** ダウンロード中のファイルは別名なので、全ファイルがあれば検証まで済んでいる。 */
    fun isInstalled(root: File, spec: ModelSpec): Boolean =
        spec.files.all { File(File(root, spec.dir), it.name).isFile }

    fun installed(context: Context, kind: ModelKind): List<ModelSpec> =
        ModelCatalog.models(context, kind).filter { isInstalled(context, it) }

    /** 定義されたファイルだけを消す。同じフォルダーの声や他のモデルには触れない。 */
    fun delete(root: File, spec: ModelSpec): Boolean {
        val dir = File(root, spec.dir)
        return spec.files
            .flatMap { listOf(File(dir, it.name), FileDownloader.partFile(File(dir, it.name))) }
            .filter { it.exists() }
            .map { it.delete() }
            .all { it }
    }
}
