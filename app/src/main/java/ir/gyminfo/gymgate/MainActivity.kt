package ir.gyminfo.gymgate

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.BatteryManager
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : BaseActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var faceStatus: TextView
    private lateinit var memberStatus: TextView
    private lateinit var batteryStatus: TextView
    private lateinit var attendanceSummary: TextView
    private lateinit var serverStatus: TextView
    private lateinit var headerSubtitle: TextView
    private lateinit var enrollButton: MaterialButton
    private lateinit var membersButton: MaterialButton
    private lateinit var settingsButton: MaterialButton

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private lateinit var detector: FaceDetector
    private lateinit var database: GymGateDatabase
    private lateinit var repository: MemberRepository
    private lateinit var embeddingEngine: FaceEmbeddingEngine
    private lateinit var config: DeviceConfig

    @Volatile private var modelReady = false
    private var cameraStarted = false
    private var processingFrame = false
    @Volatile private var enrollmentName: String? = null
    private val enrollmentSamples = mutableListOf<FloatArray>()
    private var lastEnrollmentSampleAt = 0L
    private var lastRecognitionAt = 0L
    private var lastFaceSeenAt = 0L
    @Volatile private var activeSessionMemberId: Long? = null
    private val syncBusy = AtomicBoolean(false)

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (modelReady) startCamera()
            else faceStatus.text = "در حال آماده‌سازی مدل تشخیص چهره..."
        } else {
            faceStatus.text = "برای استفاده از GymGate دسترسی دوربین لازم است."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        if (!DeviceSetupStore.isConfigured(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        config = DeviceSetupStore.get(this)
        setContentView(R.layout.activity_main)
        SystemBars.setup(this, findViewById<View>(R.id.root), dp(16), dp(12))

        previewView = findViewById(R.id.cameraPreview)
        faceStatus = findViewById(R.id.faceStatus)
        memberStatus = findViewById(R.id.memberStatus)
        batteryStatus = findViewById(R.id.batteryStatus)
        attendanceSummary = findViewById(R.id.attendanceSummary)
        serverStatus = findViewById(R.id.serverStatus)
        headerSubtitle = findViewById(R.id.headerSubtitle)
        enrollButton = findViewById(R.id.enrollButton)
        membersButton = findViewById(R.id.membersButton)
        settingsButton = findViewById(R.id.settingsButton)

        headerSubtitle.text = if (config.isWindowsConnected) {
            "${config.gymName} • ${config.role.title}"
        } else {
            "حالت مستقل • ${config.role.title}"
        }
        headerSubtitle.maxLines = 1
        headerSubtitle.ellipsize = TextUtils.TruncateAt.END
        updateServerStatus(if (config.isWindowsConnected) null else true)

        database = GymGateDatabase.getInstance(applicationContext)
        repository = MemberRepository(database.memberDao(), database.attendanceDao(), BiometricCrypto())

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        detector = FaceDetection.getClient(options)

        enrollButton.setOnClickListener { showEnrollmentDialog() }
        membersButton.setOnClickListener { showMembers() }
        settingsButton.setOnClickListener { showSettings() }
        attendanceSummary.setOnClickListener { showAttendanceLog() }
        updateBatteryStatus()
        refreshSummary()

        if (config.isWindowsConnected) startWindowsSyncLoop()

        cameraExecutor.execute {
            try {
                embeddingEngine = FaceEmbeddingEngine(assets)
                modelReady = true
                runOnUiThread {
                    faceStatus.text = "مدل تشخیص چهره آماده است"
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    ) startCamera()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    faceStatus.text = "بارگذاری مدل ناموفق بود"
                    memberStatus.text = error.localizedMessage ?: "فایل مدل پیدا نشد."
                }
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            if (modelReady) startCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onResume() {
        super.onResume()
        updateBatteryStatus()
        refreshSummary()
    }

    private fun showSettings() {
        val items = arrayOf("ظاهر برنامه", "تغییر حالت اتصال / نقش دستگاه")
        MaterialAlertDialogBuilder(this)
            .setTitle("تنظیمات")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showThemeSettings()
                    1 -> confirmResetSetup()
                }
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun showThemeSettings() {
        val labels = arrayOf("همگام با سیستم", "روشن", "تاریک")
        val values = arrayOf(ThemeManager.SYSTEM, ThemeManager.LIGHT, ThemeManager.DARK)
        val selected = values.indexOf(ThemeManager.current(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("ظاهر برنامه")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                dialog.dismiss()
                if (ThemeManager.current(this) != values[which]) {
                    ThemeManager.save(this, values[which])
                }
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun confirmResetSetup() {
        MaterialAlertDialogBuilder(this)
            .setTitle("راه‌اندازی مجدد")
            .setMessage("تنظیمات اتصال و نقش دستگاه پاک می‌شود و وارد مرحله راه‌اندازی اولیه می‌شوید. اطلاعات اعضا و تاریخچهٔ ترددها حفظ می‌شوند.")
            .setPositiveButton("ادامه") { _, _ ->
                DeviceSetupStore.clear(this)
                startActivity(Intent(this, SetupActivity::class.java))
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun updateBatteryStatus() {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        batteryStatus.text = if (percent >= 0) {
            "باتری: $percent%  •  " + if (charging) "در حال شارژ" else "بدون شارژ"
        } else "وضعیت باتری در دسترس نیست"
    }

    private fun showEnrollmentDialog() {
        val nameInput = EditText(this).apply {
            hint = "نام و نام خانوادگی عضو"
            setSingleLine(true)
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(nameInput, LinearLayout.LayoutParams(-1, -2))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("ثبت عضو جدید")
            .setMessage(
                "برای ثبت، رضایت آگاهانه عضو را دریافت کنید. چند نمونه از چهره در همین دستگاه " +
                    "به‌صورت رمزنگاری‌شده ذخیره می‌شود. تصویر خام ذخیره نمی‌شود."
            )
            .setView(container)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("رضایت دارم و ثبت کن") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isBlank()) {
                    memberStatus.text = "نام عضو را وارد کنید."
                } else {
                    cameraExecutor.execute {
                        enrollmentSamples.clear()
                        enrollmentName = name
                        lastEnrollmentSampleAt = 0L
                        activeSessionMemberId = null
                        runOnUiThread {
                            memberStatus.text = "ثبت $name: روبه‌روی دوربین بایستید."
                            faceStatus.text = "در حال نمونه‌برداری چهره..."
                        }
                    }
                }
            }
            .show()
    }

    private fun showMembers() {
        lifecycleScope.launch {
            val members = withContext(Dispatchers.IO) { repository.getAllMembers() }
            if (members.isEmpty()) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setMessage("هنوز عضوی ثبت نشده است.")
                    .setPositiveButton("باشه", null)
                    .show()
                return@launch
            }
            val statusMap = withContext(Dispatchers.IO) { repository.latestStatusByMember() }
            val labels = members.map {
                val inside = statusMap[it.id] == true
                "${it.name} • ${if (inside) "داخل" else "خارج"}"
            }.toTypedArray()
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("اعضای ثبت‌شده • برای حذف انتخاب کنید")
                .setItems(labels) { _, index ->
                    val selected = members[index]
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle("حذف ${selected.name}")
                        .setMessage("اطلاعات بیومتریک و سوابق تردد این عضو از دیتابیس همین دستگاه حذف شود؟")
                        .setNegativeButton("انصراف", null)
                        .setPositiveButton("حذف") { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) { repository.deleteMember(selected) }
                                memberStatus.text = "عضو ${selected.name} حذف شد."
                                refreshSummary()
                            }
                        }.show()
                }
                .setNegativeButton("بستن", null)
                .show()
        }
    }

    private fun showAttendanceLog() {
        lifecycleScope.launch {
            val events = withContext(Dispatchers.IO) { repository.recentEvents(80) }
            if (events.isEmpty()) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("گزارش تردد")
                    .setMessage("هنوز رویداد ورود یا خروجی ثبت نشده است.")
                    .setPositiveButton("باشه", null)
                    .show()
                return@launch
            }
            val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
            val text = events.joinToString("\n") { event ->
                val kind = if (event.eventType == AttendanceEventEntity.EVENT_ENTRY) "ورود" else "خروج"
                "${formatter.format(Date(event.timestamp))}  •  ${event.memberName}  •  $kind"
            }
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("آخرین ترددها")
                .setMessage(text)
                .setPositiveButton("بستن", null)
                .show()
        }
    }

    private fun refreshSummary() {
        if (!::repository.isInitialized) return
        lifecycleScope.launch {
            val summary = withContext(Dispatchers.IO) { repository.todaySummary() }
            attendanceSummary.text = if (summary.entries == 0 && summary.exits == 0) {
                "امروز: هنوز ترددی ثبت نشده  ‹ گزارش"
            } else {
                "امروز: ${summary.entries} ورود • ${summary.exits} خروج • ${summary.inside} نفر داخل  ‹ گزارش"
            }
        }
    }

    private fun startCamera() {
        if (cameraStarted || !modelReady) return
        cameraStarted = true
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { imageProxy -> analyzeFrame(imageProxy) }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                faceStatus.text = "دوربین فعال است • روبه‌روی دوربین بایستید"
            } catch (error: Exception) {
                cameraStarted = false
                faceStatus.text = "راه‌اندازی دوربین ناموفق بود"
                memberStatus.text = error.localizedMessage ?: "خطای ناشناخته"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(imageProxy: ImageProxy) {
        if (processingFrame) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        processingFrame = true
        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)

        detector.process(input)
            .addOnSuccessListener(cameraExecutor) { faces ->
                try {
                    if (faces.isEmpty()) {
                        val now = System.currentTimeMillis()
                        if (now - lastFaceSeenAt > 1200L) activeSessionMemberId = null
                        runOnUiThread {
                            faceStatus.text = "در انتظار مشاهده چهره..."
                            if (enrollmentName == null) memberStatus.text = "لطفاً روبه‌روی دوربین قرار بگیرید."
                        }
                        return@addOnSuccessListener
                    }
                    if (faces.size > 1) {
                        runOnUiThread {
                            faceStatus.text = "بیش از یک چهره دیده شد"
                            memberStatus.text = "برای ثبت یا شناسایی، فقط یک نفر مقابل دوربین باشد."
                        }
                        return@addOnSuccessListener
                    }
                    lastFaceSeenAt = System.currentTimeMillis()
                    val sourceBitmap = imageProxy.toBitmap()
                    val uprightBitmap = rotateBitmap(sourceBitmap, imageProxy.imageInfo.rotationDegrees)
                    val embedding = embeddingEngine.createEmbedding(uprightBitmap, faces.first())
                    handleEmbedding(embedding)
                } catch (error: Exception) {
                    runOnUiThread {
                        faceStatus.text = "تحلیل چهره ناموفق بود"
                        memberStatus.text = error.localizedMessage ?: "لطفاً دوباره تلاش کنید."
                    }
                } finally {
                    imageProxy.close()
                    processingFrame = false
                }
            }
            .addOnFailureListener(cameraExecutor) { error ->
                imageProxy.close()
                processingFrame = false
                runOnUiThread {
                    faceStatus.text = "خطا در تشخیص چهره"
                    memberStatus.text = error.localizedMessage ?: "خطای تحلیل تصویر"
                }
            }
    }

    private fun handleEmbedding(embedding: FloatArray) {
        val currentEnrollment = enrollmentName
        if (currentEnrollment != null) {
            val now = System.currentTimeMillis()
            if (now - lastEnrollmentSampleAt >= 350L) {
                enrollmentSamples.add(embedding)
                lastEnrollmentSampleAt = now
                val count = enrollmentSamples.size
                runOnUiThread {
                    faceStatus.text = "نمونه‌برداری $count از 5"
                    memberStatus.text = "چهره را روبه‌روی دوربین ثابت نگه دارید."
                }
                if (count >= ENROLLMENT_SAMPLE_COUNT) {
                    val finalEmbedding = averageEmbeddings(enrollmentSamples)
                    val finalName = currentEnrollment
                    enrollmentName = null
                    enrollmentSamples.clear()
                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            repository.addMember(finalName, finalEmbedding)
                            withContext(Dispatchers.Main) {
                                faceStatus.text = "ثبت عضو کامل شد"
                                memberStatus.text = "$finalName با موفقیت در دیتابیس ثبت شد."
                                refreshSummary()
                            }
                        } catch (error: Exception) {
                            withContext(Dispatchers.Main) {
                                faceStatus.text = "ثبت عضو ناموفق بود"
                                memberStatus.text = error.localizedMessage ?: "خطای دیتابیس"
                            }
                        }
                    }
                }
            }
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastRecognitionAt < RECOGNITION_INTERVAL_MS) return
        lastRecognitionAt = now

        lifecycleScope.launch(Dispatchers.IO) {
            val match = try { repository.findBestMatch(embedding) } catch (_: Exception) { null }
            val goodMatch = match?.takeIf { it.similarity >= MATCH_THRESHOLD }
            if (goodMatch == null) {
                withContext(Dispatchers.Main) {
                    faceStatus.text = "چهره دیده شد"
                    memberStatus.text = "عضو ناشناس • در دیتابیس ثبت نشده است."
                }
                return@launch
            }
            if (activeSessionMemberId == goodMatch.member.id) return@launch
            activeSessionMemberId = goodMatch.member.id
            val source = if (config.isWindowsConnected) {
                AttendanceEventEntity.SOURCE_WINDOWS
            } else {
                AttendanceEventEntity.SOURCE_STANDALONE
            }
            val outcome = try {
                repository.recordAttendance(goodMatch.member, config.role, goodMatch.similarity, source)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    faceStatus.text = "ثبت تردد ناموفق بود"
                    memberStatus.text = error.localizedMessage ?: "خطای دیتابیس"
                }
                return@launch
            }
            withContext(Dispatchers.Main) {
                val percent = (goodMatch.similarity.coerceIn(0f, 1f) * 100).toInt()
                when (outcome) {
                    is AttendanceOutcome.Recorded -> {
                        if (outcome.event.eventType == AttendanceEventEntity.EVENT_ENTRY) {
                            faceStatus.text = "ورود ثبت شد"
                            memberStatus.text = "خوش آمدی ${goodMatch.member.name}  •  ورود ثبت شد  •  تطبیق $percent٪"
                        } else {
                            faceStatus.text = "خروج ثبت شد"
                            memberStatus.text = "خدانگهدار ${goodMatch.member.name}  •  خروج ثبت شد  •  تطبیق $percent٪"
                        }
                    }
                    is AttendanceOutcome.Blocked -> {
                        faceStatus.text = "عضو شناسایی شد"
                        memberStatus.text = "${goodMatch.member.name}  •  ${outcome.message}  •  تطبیق $percent٪"
                    }
                }
                refreshSummary()
                if (config.isWindowsConnected) triggerWindowsSync()
            }
        }
    }

    private fun startWindowsSyncLoop() {
        lifecycleScope.launch {
            while (isActive) {
                syncWindowsOnce()
                delay(15_000L)
            }
        }
    }

    private fun triggerWindowsSync() {
        if (!::config.isInitialized || !config.isWindowsConnected) return
        lifecycleScope.launch { syncWindowsOnce() }
    }

    private suspend fun syncWindowsOnce() {
        if (!syncBusy.compareAndSet(false, true)) return
        try {
            val current = config
            val server = current.serverUrl ?: return
            val token = current.deviceToken ?: current.pairingToken ?: return
            val pending = withContext(Dispatchers.IO) { repository.pendingSync(20) }
            val sentIds = mutableListOf<Long>()
            for (event in pending) {
                val ok = withContext(Dispatchers.IO) {
                    WindowsApiClient.sendAttendance(server, token, current, event)
                }
                if (ok) sentIds.add(event.id) else break
            }
            withContext(Dispatchers.IO) { repository.markSynced(sentIds) }
            val healthy = withContext(Dispatchers.IO) { WindowsApiClient.health(server, token) }
            withContext(Dispatchers.Main) { updateServerStatus(healthy) }
        } finally {
            syncBusy.set(false)
        }
    }

    private fun updateServerStatus(online: Boolean?) {
        when {
            !config.isWindowsConnected -> {
                serverStatus.text = "حالت مستقل • ذخیره محلی امن"
                serverStatus.setTextColor(getColor(R.color.gymgate_muted))
            }
            online == true -> {
                serverStatus.text = "پنل ویندوز متصل"
                serverStatus.setTextColor(getColor(R.color.gymgate_success))
            }
            online == false -> {
                serverStatus.text = if (config.paired) "پنل در دسترس نیست • ذخیره محلی" else "در انتظار اتصال • ذخیره محلی"
                serverStatus.setTextColor(getColor(R.color.gymgate_muted))
            }
            else -> {
                serverStatus.text = if (config.paired) "بررسی اتصال..." else "در انتظار اتصال • ذخیره محلی"
                serverStatus.setTextColor(getColor(R.color.gymgate_muted))
            }
        }
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun averageEmbeddings(samples: List<FloatArray>): FloatArray {
        val result = FloatArray(samples.first().size)
        samples.forEach { sample -> for (i in result.indices) result[i] += sample[i] }
        for (i in result.indices) result[i] /= samples.size.toFloat()
        val norm = kotlin.math.sqrt(result.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-12f)
        for (i in result.indices) result[i] /= norm
        return result
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        super.onDestroy()
        if (::detector.isInitialized) detector.close()
        if (::embeddingEngine.isInitialized) embeddingEngine.close()
        cameraExecutor.shutdown()
    }

    companion object {
        private const val ENROLLMENT_SAMPLE_COUNT = 5
        private const val RECOGNITION_INTERVAL_MS = 900L
        // Initial threshold; calibrate with consenting members on each target device.
        private const val MATCH_THRESHOLD = 0.58f
    }
}
