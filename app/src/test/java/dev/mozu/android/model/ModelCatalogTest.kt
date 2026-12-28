package dev.mozu.android.model

import dev.mozu.android.asr.AsrBackends
import dev.mozu.android.asr.AsrEngine
import dev.mozu.android.tts.TtsBackends
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelCatalogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val models = ModelCatalog.parse(File("src/main/assets/model_catalog.json").readText())
    private val store by lazy { ModelStore(tmp.root, models) }

    private fun install(spec: ModelSpec) = spec.files.forEach {
        File(File(tmp.root, spec.dir).apply { mkdirs() }, it.name).writeText("x")
    }

    @Test
    fun bundledCatalogIsValid() {
        assertEquals(models.size, models.map { it.id }.distinct().size)
        val paths = models.flatMap { m -> m.files.map { "${m.dir}/${it.name}" } }
        assertEquals("保存先が重複しています", paths.size, paths.distinct().size)
        for (m in models) {
            assertTrue(m.languages.isNotEmpty())
            when (m.kind) {
                ModelKind.ASR -> {
                    assertTrue(m.backend, m.backend in AsrBackends.ids)
                    listOf("encoder", "decoder", "tokens").forEach { m.fileName(it) }
                }
                ModelKind.TTS -> {
                    assertTrue(m.backend, m.backend in TtsBackends.ids)
                    m.fileName("model")
                }
            }
            for (f in m.files) {
                assertTrue(f.size > 0)
                assertTrue(f.sha256.matches(Regex("[0-9a-f]{64}")))
                // 差し替わらないよう、リビジョンを固定した HTTPS の URL だけを許す
                f.url?.let {
                    assertTrue(
                        it,
                        it.matches(Regex("https://huggingface\\.co/.+/resolve/[0-9a-f]{40}/.+")),
                    )
                }
            }
        }
    }

    @Test
    fun unsupportedLanguageFallsBackToModelLanguage() {
        val ja = models.first { it.kind == ModelKind.ASR }
        val multi = ja.copy(languages = listOf("ja", "en"))
        assertEquals("ja", AsrEngine.resolveLanguage(ja, "en"))
        assertEquals("en", AsrEngine.resolveLanguage(multi, "en"))
    }

    @Test
    fun partialDownloadIsNotInstalled() {
        val spec = models.first { it.files.size > 1 }
        install(spec)
        assertTrue(store.isInstalled(spec))
        val last = File(File(tmp.root, spec.dir), spec.files.last().name)
        assertTrue(last.renameTo(FileDownloader.partFile(last)))
        assertFalse(store.isInstalled(spec))
    }

    @Test
    fun deleteKeepsOtherFiles() {
        models.forEach(::install)
        val voice = File(tmp.root, "tts/voices/a.voice.gguf").apply {
            parentFile!!.mkdirs()
            writeText("v")
        }
        val tts = models.first { it.kind == ModelKind.TTS }
        val flatAsr = models.first { it.dir == "asr" }
        assertTrue(store.delete(tts))
        assertTrue(store.delete(flatAsr))
        assertFalse(store.isInstalled(tts))
        assertTrue(voice.isFile)
        models.filter {
            it != tts && it != flatAsr
        }.forEach { assertTrue(store.isInstalled(it)) }
    }
}
