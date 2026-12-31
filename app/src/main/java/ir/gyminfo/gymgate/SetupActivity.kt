package ir.gyminfo.gymgate

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.integration.android.IntentIntegrator
import org.json.JSONObject
import java.net.URI

class SetupActivity : AppCompatActivity() {
    private var config: Pairing? = null
    private var phoneCount = 1
    private var primary = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (DeviceSetupStore.isConfigured(this)) openKiosk() else welcome()
    }

    private fun welcome() {
        val root = page("راه‌اندازی GymGate", "برای شروع، نوع سیستم مدیریت باشگاه را انتخاب کنید.")
        root.addView(button("باشگاه من سیستم کامپیوتری دارد", true) { windowsPath() })
        root.addView(button("باشگاه من کامپیوتر ندارد", false) { standalonePath() })
        setContentView(root)
    }

    private fun windowsPath() {
        val root = page("اتصال به ویندوز", "در برنامه ویندوز، بخش «افزودن دستگاه» را باز کنید و QR اتصال را نمایش دهید. گوشی و کامپیوتر باید روی یک شبکه محلی باشند.")
        root.addView(button("اسکن کد QR ویندوز", true) {
            IntentIntegrator(this).setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setPrompt("کد اتصال پنل ویندوز را اسکن کنید").setBeepEnabled(false)
                .setOrientationLocked(true).initiateScan()
        })
        root.addView(button("بازگشت", false) { welcome() })
        setContentView(root)
    }

    @Deprecated("ZXing uses the legacy activity result contract.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data) ?: return
        if (result.contents.isNullOrBlank()) { windowsPath(); return }
        try {
            config = parseQr(result.contents)
            windowsRole()
        } catch (e: Exception) {
            MaterialAlertDialogBuilder(this).setTitle("QR معتبر نیست")
                .setMessage(e.message ?: "از پنل ویندوز یک کد جدید دریافت کنید.")
                .setPositiveButton("اسکن مجدد") { _, _ -> windowsPath() }
                .setNegativeButton("بازگشت") { _, _ -> welcome() }.show()
        }
    }

    private fun parseQr(raw: String): Pairing {
        val j = JSONObject(raw)
        require(j.optInt("version") == 1) { "نسخه QR پشتیبانی نمی‌شود." }
        val url = j.optString("serverUrl").trim().trimEnd('/')
        val token = j.optString("pairingToken").trim()
        val name = j.optString("gymName", "باشگاه شما")
        val expiry = j.optLong("expiresAtEpochSeconds")
        val uri = URI(url)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) { "آدرس سرور باید HTTPS معتبر باشد." }
        require(token.length >= 24) { "توکن اتصال معتبر نیست." }
        require(expiry > System.currentTimeMillis() / 1000L) { "کد اتصال منقضی شده است." }
        val locker = j.optString("lockerProtocolId").takeIf { it.isNotBlank() && it != "null" }
        return Pairing(url, token, name, locker)
    }

    private fun windowsRole() {
        val c = requireNotNull(config)
        val supportedLocker = c.lockerProtocol in SUPPORTED_LOCKER_PROTOCOLS
        val roles = mutableListOf(DeviceRole.ENTRY_EXIT, DeviceRole.ENTRY_ONLY, DeviceRole.EXIT_ONLY)
        if (supportedLocker) roles.add(DeviceRole.LOCKER)
        MaterialAlertDialogBuilder(this).setTitle("نقش این گوشی")
            .setMessage("اتصال به " + c.gymName + " شناسایی شد. نقش اولیه را انتخاب کنید. تنظیمات دیگر از پنل ویندوز انجام می‌شوند." +
                if (supportedLocker) "" else " پروتکل رختکن این مجموعه در نسخه فعلی پشتیبانی نمی‌شود.")
            .setSingleChoiceItems(roles.map { it.title }.toTypedArray(), 0) { dialog, index ->
                val role = roles[index]
                DeviceSetupStore.saveWindows(this, c.url, c.token, c.gymName, role, c.lockerProtocol)
                dialog.dismiss()
                saved("گوشی با نقش «" + role.title + "» برای " + c.gymName + " آماده شد.")
            }.setNegativeButton("بازگشت", null).show()
    }

    private fun standalonePath() {
        MaterialAlertDialogBuilder(this).setTitle("چند گوشی استفاده می‌کنید؟")
            .setMessage("اگر چند گوشی دارید، گوشی قوی‌تر و مطمئن‌تر را به‌عنوان دستگاه اصلی انتخاب کنید. این گوشی باید همیشه روشن و در دسترس باشد.")
            .setItems(arrayOf("یک گوشی", "چند گوشی")) { _, which ->
                phoneCount = if (which == 0) 1 else 2
                if (phoneCount == 1) standaloneRole() else multiPhone()
            }.setNegativeButton("بازگشت") { _, _ -> welcome() }.show()
    }

    private fun askPhoneCount() {
        val countInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("2")
            hint = "تعداد گوشی‌ها"
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        MaterialAlertDialogBuilder(this).setTitle("تعداد گوشی‌ها")
            .setMessage("تعداد گوشی‌هایی را که قرار است در این باشگاه استفاده شوند وارد کنید.")
            .setView(countInput)
            .setPositiveButton("ادامه") { _, _ ->
                val count = countInput.text.toString().toIntOrNull()
                if (count == null || count < 2 || count > 50) {
                    MaterialAlertDialogBuilder(this).setMessage("تعداد باید عددی بین ۲ تا ۵۰ باشد.")
                        .setPositiveButton("تلاش دوباره") { _, _ -> askPhoneCount() }.show()
                } else {
                    phoneCount = count
                    multiPhone()
                }
            }
            .setNegativeButton("بازگشت") { _, _ -> standalonePath() }.show()
    }

    private fun multiPhone() {
        MaterialAlertDialogBuilder(this).setTitle("انتخاب گوشی اصلی")
            .setMessage("در این نسخه، سرور محلی و همگام‌سازی چندگوشی هنوز پیاده‌سازی نشده است. برای جلوگیری از ایجاد دیتابیس‌های جدا، فعلاً فقط گوشی اصلی باید تردد واقعی ثبت کند.")
            .setPositiveButton("این گوشی، گوشی اصلی است") { _, _ -> primary = true; standaloneRole() }
            .setNegativeButton("این گوشی، گوشی دوم است") { _, _ ->
                MaterialAlertDialogBuilder(this).setTitle("گوشی دوم هنوز قابل اتصال نیست")
                    .setMessage("ابتدا گوشی اصلی را راه‌اندازی کنید. اتصال گوشی‌های دیگر در نسخه بعدی اضافه می‌شود.")
                    .setPositiveButton("متوجه شدم") { _, _ -> welcome() }.show()
            }.setNeutralButton("بازگشت") { _, _ -> standalonePath() }.show()
    }

    private fun standaloneRole() {
        val roles = arrayOf(DeviceRole.ENTRY_EXIT, DeviceRole.ENTRY_ONLY, DeviceRole.EXIT_ONLY)
        MaterialAlertDialogBuilder(this).setTitle("کار این گوشی چیست؟")
            .setMessage("حالت مستقل فقط برای مدیریت ورود و خروج است. مدیریت رختکن در این حالت فعال نیست.")
            .setSingleChoiceItems(arrayOf("ورود و خروج", "فقط ورود", "فقط خروج"), 0) { dialog, index ->
                DeviceSetupStore.saveStandalone(this, roles[index], phoneCount, primary)
                dialog.dismiss()
                saved("حالت مستقل با نقش «" + roles[index].title + "» ذخیره شد.")
            }.setNegativeButton("بازگشت", null).show()
    }

    private fun saved(message: String) {
        MaterialAlertDialogBuilder(this).setTitle("تنظیمات ذخیره شد").setMessage(message)
            .setCancelable(false).setPositiveButton("شروع") { _, _ -> openKiosk() }.show()
    }

    private fun openKiosk() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun page(title: String, description: String): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
            setBackgroundColor(getColor(R.color.gymgate_background))
        }
        root.addView(TextView(this).apply {
            text = "GYMGATE"; textSize = 13f; letterSpacing = .14f
            setTextColor(getColor(R.color.gymgate_primary)); setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = title; textSize = 27f; setTextColor(getColor(R.color.gymgate_on_background))
            setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(12), 0, dp(12))
        })
        root.addView(TextView(this).apply {
            text = description; textSize = 16f; setTextColor(getColor(R.color.gymgate_muted))
            setPadding(0, 0, 0, dp(28))
        })
        return root
    }

    private fun button(label: String, primary: Boolean, click: () -> Unit) = MaterialButton(this).apply {
        text = label; isAllCaps = false; cornerRadius = dp(16); minHeight = dp(56)
        if (!primary) { setBackgroundColor(getColor(R.color.gymgate_surface)); setTextColor(getColor(R.color.gymgate_on_surface)) }
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private data class Pairing(val url: String, val token: String, val gymName: String, val lockerProtocol: String?)

    companion object {
        // Add protocol IDs here only after a real adapter has been implemented and tested.
        private val SUPPORTED_LOCKER_PROTOCOLS = emptySet<String>()
    }
}
