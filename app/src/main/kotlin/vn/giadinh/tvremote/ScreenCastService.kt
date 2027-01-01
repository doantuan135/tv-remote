package vn.giadinh.tvremote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.giadinh.tvremote.core.CastServer

sealed interface CastState {
    data object Idle : CastState
    data object Starting : CastState
    data class Casting(val url: String) : CastState
    data class Error(val message: String) : CastState
}

private const val CHANNEL_ID = "screen_cast"
private const val NOTIF_ID = 42
private const val MAX_EDGE_PX = 1280
private const val MIN_FRAME_INTERVAL_MS = 65L
private const val JPEG_QUALITY = 70

/** Chieu man hinh dien thoai len trinh duyet tivi LG qua Wi-Fi nha (dung duoc tren Pixel). */
class ScreenCastService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: CastServer? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var reusableBitmap: Bitmap? = null
    private var lastFrameAt = 0L
    private var activeUrl: String? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() = tearDown(CastState.Idle)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                tearDown(CastState.Idle)
                return START_NOT_STICKY
            }
            ACTION_REOPEN -> {
                activeUrl?.let { openOnTv(it) }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                if (data == null) {
                    tearDown(CastState.Error("Không có quyền quay màn hình"))
                    return START_NOT_STICKY
                }
                beginCast(resultCode, data)
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (projection != null && server != null) recreateCapture()
    }

    private fun beginCast(resultCode: Int, data: Intent) {
        tearDownCaptureOnly()
        _state.value = CastState.Starting
        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val network = HomeNetwork.current(this)
        if (network == null) {
            tearDown(CastState.Error("Điện thoại chưa vào Wi-Fi nhà"))
            return
        }

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val mp = manager.getMediaProjection(resultCode, data)
            if (mp == null) {
                tearDown(CastState.Error("Không khởi tạo được chế độ chiếu màn hình"))
                return
            }
            val thread = HandlerThread("ScreenCastCapture").apply { start() }
            val handler = Handler(thread.looper)
            captureThread = thread
            captureHandler = handler
            mp.registerCallback(projectionCallback, handler)
            projection = mp

            val castServer = CastServer(port = 0).apply { start() }
            server = castServer
            recreateCapture()

            val url = castServer.urlFor(network.ip)
            activeUrl = url
            _state.value = CastState.Casting(url)
            openOnTv(url)
        } catch (e: Exception) {
            tearDown(CastState.Error(e.message ?: "Không thể bắt đầu chiếu màn hình"))
        }
    }

    private fun recreateCapture() {
        val (width, height, density) = captureMetrics()
        val handler = captureHandler ?: return
        val oldReader = reader
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader.setOnImageAvailableListener({ r -> encodeLatest(r, width, height) }, handler)
        reader = imageReader
        reusableBitmap?.recycle()
        reusableBitmap = null

        val existing = display
        if (existing != null) {
            // Android 14+ chi cho goi createVirtualDisplay 1 lan tren moi MediaProjection.
            existing.resize(width, height, density)
            existing.surface = imageReader.surface
        } else {
            display = projection?.createVirtualDisplay(
                "RemoteTiviCast",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null,
                handler,
            )
        }
        oldReader?.close()
    }

    private fun encodeLatest(r: ImageReader, width: Int, height: Int) {
        val image = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAt < MIN_FRAME_INTERVAL_MS) return
            lastFrameAt = now

            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val fullWidth = width + rowPadding / pixelStride
            val bmp = reusableBitmap?.takeIf { it.width == fullWidth && it.height == height }
                ?: Bitmap.createBitmap(fullWidth, height, Bitmap.Config.ARGB_8888).also {
                    reusableBitmap?.recycle()
                    reusableBitmap = it
                }
            bmp.copyPixelsFromBuffer(plane.buffer)

            val output = ByteArrayOutputStream(64 * 1024)
            if (fullWidth == width) {
                bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            } else {
                val cropped = Bitmap.createBitmap(bmp, 0, 0, width, height)
                try { cropped.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output) } finally { cropped.recycle() }
            }
            server?.pushFrame(output.toByteArray())
        } catch (_: Exception) {
            // Bo qua khung hinh loi khi dang xoay man hinh.
        } finally {
            image.close()
        }
    }

    private fun captureMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        val rawW: Int
        val rawH: Int
        val density: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            rawW = bounds.width()
            rawH = bounds.height()
            density = resources.displayMetrics.densityDpi
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            rawW = dm.widthPixels
            rawH = dm.heightPixels
            density = dm.densityDpi
        }
        val longest = maxOf(rawW, rawH).coerceAtLeast(1)
        val scale = if (longest > MAX_EDGE_PX) MAX_EDGE_PX.toFloat() / longest else 1f
        val w = ((rawW * scale).toInt() and 0xFFFE).coerceAtLeast(2)
        val h = ((rawH * scale).toInt() and 0xFFFE).coerceAtLeast(2)
        return Triple(w, h, density)
    }

    private fun openOnTv(url: String) {
        val app = application as RemoteApp
        scope.launch {
            try {
                app.session.use { it.openUrl(url) }
            } catch (e: IOException) {
                val msg = e.message ?: "Không mở được trình duyệt trên tivi"
                withContext(Dispatchers.Main) { tearDown(CastState.Error(msg)) }
            }
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "Chiếu màn hình lên tivi", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 20, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 21, Intent(this, ScreenCastService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cast)
            .setContentTitle("Đang chiếu màn hình lên tivi")
            .setContentText("Chạm để quay lại app hoặc dừng chiếu")
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(Notification.Action.Builder(null, "Dừng chiếu", stopIntent).build())
            .build()
    }

    private fun tearDownCaptureOnly() {
        display?.release()
        display = null
        reader?.close()
        reader = null
        reusableBitmap?.recycle()
        reusableBitmap = null
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
        server?.stop()
        server = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        activeUrl = null
    }

    private fun tearDown(nextState: CastState) {
        tearDownCaptureOnly()
        _state.value = nextState
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        tearDownCaptureOnly()
        scope.cancel()
        if (_state.value is CastState.Casting || _state.value is CastState.Starting) _state.value = CastState.Idle
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "vn.giadinh.tvremote.CAST_START"
        private const val ACTION_STOP = "vn.giadinh.tvremote.CAST_STOP"
        private const val ACTION_REOPEN = "vn.giadinh.tvremote.CAST_REOPEN"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "result_data"

        private val _state = MutableStateFlow<CastState>(CastState.Idle)
        val state = _state.asStateFlow()

        fun clearError() {
            if (_state.value is CastState.Error) _state.value = CastState.Idle
        }

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCastService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenCastService::class.java).setAction(ACTION_STOP))
        }

        fun reopenOnTv(context: Context) {
            context.startService(Intent(context, ScreenCastService::class.java).setAction(ACTION_REOPEN))
        }
    }
}
