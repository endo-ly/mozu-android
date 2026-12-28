package dev.mozu.android.model

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.mozu.android.MainActivity
import dev.mozu.android.R
import dev.mozu.android.container
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val doneBytes: Long, val totalBytes: Long) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/** モデルのダウンロード操作と進捗。完了または中止したモデルは states から消える。 */
class ModelDownloads(private val context: Context) {
    private val cancelled: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    fun start(spec: ModelSpec) {
        val current = _states.value[spec.id]
        if (current != null && current !is DownloadState.Failed) return
        cancelled.remove(spec.id)
        set(spec.id, DownloadState.Queued)
        try {
            ContextCompat.startForegroundService(
                context,
                ModelDownloadService.startIntent(context, spec.id),
            )
        } catch (e: IllegalStateException) {
            set(spec.id, DownloadState.Failed("ダウンロードを開始できませんでした"))
        }
    }

    fun cancel(spec: ModelSpec) {
        cancelled.add(spec.id)
        set(spec.id, null)
    }

    /** サービスが止まったとき、待機中と実行中のものを再開可能な状態にする。 */
    internal fun interruptAll() {
        _states.update { states ->
            states.mapValues { (_, s) -> if (s is DownloadState.Failed) s else INTERRUPTED }
        }
    }

    internal fun isCancelled(id: String): Boolean = id in cancelled

    internal fun set(id: String, state: DownloadState?) {
        _states.update { if (state == null) it - id else it + (id to state) }
    }

    internal companion object {
        val INTERRUPTED = DownloadState.Failed("中断されました。続きから再開できます")
    }
}

/** 数 GB の取得が画面を離れても続くよう、フォアグラウンドで 1 つずつダウンロードする。 */
class ModelDownloadService : Service() {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "mozu-model-download") }

    private val models by lazy { container.models }
    private val downloads by lazy { container.downloads }

    @Volatile
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.download_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(getString(R.string.download_preparing), null),
            if (Build.VERSION.SDK_INT >=
                Build.VERSION_CODES.Q
            ) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
        val spec = intent?.getStringExtra(EXTRA_MODEL_ID)?.let(models::find)
        executor.execute {
            if (spec != null) run(spec)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Android 15 以降の dataSync 実行時間上限。取得済みの分は残り、次回は続きから再開する。 */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        executor.shutdownNow()
        downloads.interruptAll()
        super.onDestroy()
    }

    private fun run(spec: ModelSpec) {
        val isCancelled = { stopping || downloads.isCancelled(spec.id) }
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mozu:model-download")
        try {
            if (isCancelled()) throw CancellationException()
            lock.acquire(6 * 60 * 60 * 1000L)
            downloadAll(spec, isCancelled)
            downloads.set(spec.id, null)
        } catch (e: CancellationException) {
            onInterrupted(spec)
        } catch (e: InterruptedException) {
            onInterrupted(spec)
        } catch (e: Exception) {
            Log.w(TAG, "モデルのダウンロードに失敗: ${spec.id}", e)
            downloads.set(spec.id, DownloadState.Failed(e.message ?: "ダウンロードに失敗しました"))
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private fun onInterrupted(spec: ModelSpec) {
        downloads.set(
            spec.id,
            if (downloads.isCancelled(spec.id)) null else ModelDownloads.INTERRUPTED,
        )
    }

    private fun downloadAll(spec: ModelSpec, isCancelled: () -> Boolean) {
        val dir = models.dir(spec).apply { mkdirs() }
        val pending = spec.files.filterNot { File(dir, it.name).isFile }
        val remaining = pending.sumOf {
            it.size -
                FileDownloader.partFile(File(dir, it.name)).length()
        }
        if (dir.usableSpace < remaining + FREE_SPACE_MARGIN) {
            throw IOException("空き容量が足りません（あと ${formatGb(remaining + FREE_SPACE_MARGIN)} 必要）")
        }

        val total = spec.totalBytes
        var finished = total - pending.sumOf { it.size }
        var lastPercent = -1
        val downloader = FileDownloader()
        for (file in pending) {
            val url = file.url ?: throw IOException("このモデルはまだ配布されていません")
            downloader.download(
                url,
                File(dir, file.name),
                file.size,
                file.sha256,
                isCancelled,
            ) { done ->
                val percent = ((finished + done) * 100 / total).toInt()
                if (percent != lastPercent) {
                    lastPercent = percent
                    if (!isCancelled()) {
                        downloads.set(spec.id, DownloadState.Running(finished + done, total))
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIFICATION_ID, notification(spec.name, percent))
                    }
                }
            }
            finished += file.size
        }
    }

    private fun notification(text: String, percent: Int?): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.download_title))
            .setContentText(text)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    companion object {
        private const val TAG = "MozuModelDownload"
        private const val CHANNEL_ID = "mozu_model_download"
        private const val NOTIFICATION_ID = 2001
        private const val EXTRA_MODEL_ID = "model_id"
        private const val FREE_SPACE_MARGIN = 200L * 1024 * 1024

        internal fun startIntent(context: Context, modelId: String): Intent =
            Intent(context, ModelDownloadService::class.java).putExtra(EXTRA_MODEL_ID, modelId)
    }
}

fun formatGb(bytes: Long): String = "%.2f GB".format(bytes / 1e9)
