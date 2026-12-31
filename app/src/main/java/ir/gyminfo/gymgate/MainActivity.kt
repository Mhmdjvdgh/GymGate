package ir.gyminfo.gymgate

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.BatteryManager
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var faceStatus: TextView
    private lateinit var memberStatus: TextView
    private lateinit var batteryStatus: TextView
    private lateinit var enrollButton: MaterialButton
    private lateinit var membersButton: MaterialButton
    private lateinit var settingsButton: MaterialButton

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private lateinit var detector: FaceDetector
    private lateinit var database: GymGateDatabase
    private lateinit var repository: MemberRepository
    private lateinit var embeddingEngine: FaceEmbeddingEngine

    @Volatile private var modelReady = false
    private var cameraStarted = false
    private var processingFrame = false
    private var enrollmentName: String? = null
    private val enrollmentSamples = mutableListOf<FloatArray>()
    private var lastEnrollmentSampleAt = 0L
    private var lastRecognitionAt = 0L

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
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.cameraPreview)
        faceStatus = findViewById(R.id.faceStatus)
        memberStatus = findViewById(R.id.memberStatus)
        batteryStatus = findViewById(R.id.batteryStatus)
        enrollButton = findViewById(R.id.enrollButton)
        membersButton = findViewById(R.id.membersButton)
        settingsButton = findViewById(R.id.settingsButton)

        database = GymGateDatabase.getInstance(applicationContext)
        repository = MemberRepository(database.memberDao(), BiometricCrypto())

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .build()
        detector = FaceDetection.getClient(options)

        enrollButton.setOnClickListener { showEnrollmentDialog() }
        membersButton.setOnClickListener { showMembers() }
        settingsButton.setOnClickListener { showThemeSettings() }
        updateBatteryStatus()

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
    }

    private fun showThemeSettings() {
        val labels = arrayOf("همگام با سیستم", "روشن", "تاریک")
        val values = arrayOf(ThemeManager.SYSTEM, ThemeManager.LIGHT, ThemeManager.DARK)
        val selected = values.indexOf(ThemeManager.current(this)).coerceAtLeast(0)
        AlertDialog.Builder(this)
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
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("ثبت عضو جدید")
            .setMessage(
                "برای ثبت، رضایت آگاهانه عضو را دریافت کنید. چند نمونه از چهره در همین دستگاه " +
                    "به‌صورت رمزنگاری‌شده ذخیره می‌شود. تصویر خام ذخیره نمی‌شود."
            )
            .setView(nameInput)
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
                AlertDialog.Builder(this@MainActivity)
                    .setMessage("هنوز عضوی ثبت نشده است.")
                    .setPositiveButton("باشه", null)
                    .show()
                return@launch
            }
            val labels = members.map { it.name }.toTypedArray()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("اعضای ثبت‌شده • برای حذف انتخاب کنید")
                .setItems(labels) { _, index ->
                    val selected = members[index]
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("حذف " + selected.name)
                        .setMessage("اطلاعات بیومتریک این عضو از دیتابیس همین دستگاه حذف شود؟")
                        .setNegativeButton("انصراف", null)
                        .setPositiveButton("حذف") { _, _ ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                repository.deleteMember(selected)
                                withContext(Dispatchers.Main) {
                                    memberStatus.text = "عضو " + selected.name + " حذف شد."
                                }
                            }
                        }.show()
                }
                .setNegativeButton("بستن", null)
                .show()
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
            withContext(Dispatchers.Main) {
                if (match == null || match.similarity < MATCH_THRESHOLD) {
                    faceStatus.text = "چهره دیده شد"
                    memberStatus.text = "عضو ناشناس • در دیتابیس ثبت نشده است."
                } else {
                    faceStatus.text = "عضو شناسایی شد"
                    memberStatus.text =
                        "خوش آمدی ${match.member.name}  •  تطبیق ${(match.similarity * 100).toInt()}٪"
                }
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

    override fun onDestroy() {
        super.onDestroy()
        if (::detector.isInitialized) detector.close()
        if (::embeddingEngine.isInitialized) embeddingEngine.close()
        if (::database.isInitialized) database.close()
        cameraExecutor.shutdown()
    }

    companion object {
        private const val ENROLLMENT_SAMPLE_COUNT = 5
        private const val RECOGNITION_INTERVAL_MS = 900L
        // Initial threshold; calibrate with consenting members on each target device.
        private const val MATCH_THRESHOLD = 0.58f
    }
}
