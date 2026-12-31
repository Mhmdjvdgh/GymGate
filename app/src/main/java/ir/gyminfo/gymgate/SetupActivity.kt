package ir.gyminfo.gymgate

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.integration.android.IntentIntegrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI

class SetupActivity : BaseActivity() {
    private var pairing: Pairing? = null
    private var phoneCount = 1
    private var isPrimary = true
    private var selectedRole = DeviceRole.ENTRY_EXIT
    private var step = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        if (DeviceSetupStore.isConfigured(this)) openKiosk() else welcome()
    }

    private fun show(root: View) {
        setContentView(root)
        SystemBars.setup(this, root, baseTop = root.paddingTop, baseBottom = root.paddingBottom)
        root.alpha = 0f
        root.translationY = dp(12).toFloat()
        root.animate().alpha(1f).translationY(0f).setDuration(180L).start()
    }

    private fun welcome() {
        step = 1
        val root = page(
            "راه‌اندازی باشگاه",
            "برای شروع، روش مدیریت GymGate را انتخاب کنید.",
            "مرحله ۱ از ۳"
        )
        addPageContent(root, optionCard("سیستم ویندوز دارم", "اتصال گوشی‌ها به پنل مرکزی باشگاه", "computer", true) { windowsPath() })
        addPageContent(root, optionCard("بدون کامپیوتر", "مدیریت ورود و خروج مستقیماً با گوشی", "smartphone", false) { standalonePath() })
        addPageContent(root, info("هر دو روش با یک اپلیکیشن انجام می‌شوند. نقش هر گوشی در مراحل بعدی مشخص می‌شود."))
        show(root)
    }

    private fun windowsPath() {
        step = 2
        val root = page("اتصال به پنل ویندوز", "در برنامه GymGate ویندوز، بخش «افزودن دستگاه» را باز کنید. گوشی و کامپیوتر باید به یک شبکه محلی متصل باشند.", "مرحله ۲ از ۳")
        addPageContent(root, info("کد QR شامل اطلاعات امن اتصال و مجوز ثبت این گوشی است. از اسکن کدهای ناشناس خودداری کنید."))
        addPageContent(root, primaryButton("اسکن کد QR", "کد نمایش‌داده‌شده در ویندوز را اسکن کنید") {
            IntentIntegrator(this).setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setPrompt("کد اتصال GymGate را اسکن کنید").setBeepEnabled(false)
                .setOrientationLocked(true).initiateScan()
        })
        addPageContent(root, secondaryButton("بازگشت") { welcome() })
        show(root)
    }

    @Deprecated("ZXing uses the legacy activity result contract.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data) ?: return
        if (result.contents.isNullOrBlank()) { windowsPath(); return }
        try {
            pairing = parseQr(result.contents)
            windowsRole()
        } catch (e: Exception) {
            MaterialAlertDialogBuilder(this).setTitle("اتصال برقرار نشد")
                .setMessage(e.message ?: "کد QR معتبر نیست. از پنل ویندوز کد جدیدی بگیرید.")
                .setPositiveButton("اسکن مجدد") { _, _ -> windowsPath() }
                .setNegativeButton("بازگشت") { _, _ -> welcome() }.show()
        }
    }

    private fun parseQr(raw: String): Pairing {
        val j = JSONObject(raw)
        require(j.optInt("version") == 1) { "نسخه کد اتصال پشتیبانی نمی‌شود." }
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
        val c = requireNotNull(pairing)
        val roles = mutableListOf(DeviceRole.ENTRY_EXIT, DeviceRole.ENTRY_ONLY, DeviceRole.EXIT_ONLY)
        val lockerSupported = c.lockerProtocol in SUPPORTED_LOCKER_PROTOCOLS
        if (lockerSupported) roles.add(DeviceRole.LOCKER)
        val root = page("نقش این گوشی", "اتصال به «${c.gymName}» شناسایی شد. مشخص کنید این گوشی در کدام بخش نصب می‌شود.", "مرحله ۳ از ۳")
        roles.forEach { role ->
            addPageContent(root, optionCard(
                role.title,
                when (role) {
                    DeviceRole.ENTRY_EXIT -> "تشخیص ورود یا خروج بر اساس وضعیت فعلی عضو"
                    DeviceRole.ENTRY_ONLY -> "ثبت ورود اعضا؛ خروج از این دستگاه ثبت نمی‌شود"
                    DeviceRole.EXIT_ONLY -> "ثبت خروج اعضا؛ ورود از این دستگاه ثبت نمی‌شود"
                    DeviceRole.LOCKER -> "تخصیص کمد از طریق پروتکل پشتیبانی‌شده"
                }, "check", role == DeviceRole.ENTRY_EXIT
            ) {
                selectedRole = role
                connectWindows(c, role)
            })
        }
        if (!lockerSupported) addPageContent(root, info("گزینه رختکن نمایش داده نشده است؛ پروتکل ارتباطی این رختکن هنوز در اپ پشتیبانی نمی‌شود."))
        addPageContent(root, secondaryButton("بازگشت") { windowsPath() })
        show(root)
    }

    private fun connectWindows(c: Pairing, role: DeviceRole) {
        val progress = MaterialAlertDialogBuilder(this)
            .setTitle("در حال اتصال به پنل ویندوز")
            .setMessage("لطفاً چند لحظه صبر کنید...")
            .setCancelable(false)
            .show()
        lifecycleScope.launch {
            val deviceId = DeviceSetupStore.deviceId(this@SetupActivity)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    WindowsApiClient.pair(c.url, c.token, deviceId, role, c.lockerProtocol, c.gymName)
                }
            }
            progress.dismiss()
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { paired ->
                DeviceSetupStore.saveWindows(
                    this@SetupActivity, c.url, c.token, paired.gymName, role,
                    c.lockerProtocol, paired.deviceToken, true
                )
                saved(
                    "گوشی برای «${paired.gymName}» با نقش «${role.title}» تنظیم شد.",
                    "اتصال به پنل ویندوز برقرار شد و دستگاه ثبت شد."
                )
            }.onFailure { error ->
                MaterialAlertDialogBuilder(this@SetupActivity)
                    .setTitle("اتصال به پنل ویندوز برقرار نشد")
                    .setMessage(
                        (error.message ?: "خطای ناشناخته") +
                            "\n\nمی‌توانید دوباره تلاش کنید یا تنظیمات را بدون اتصال ذخیره کنید تا رویدادها به‌صورت محلی ذخیره و بعداً همگام‌سازی شوند."
                    )
                    .setPositiveButton("تلاش دوباره") { _, _ -> connectWindows(c, role) }
                    .setNeutralButton("ذخیره بدون اتصال") { _, _ ->
                        DeviceSetupStore.saveWindows(
                            this@SetupActivity, c.url, c.token, c.gymName, role,
                            c.lockerProtocol, null, false
                        )
                        saved(
                            "گوشی برای «${c.gymName}» با نقش «${role.title}» تنظیم شد.",
                            "در حال حاضر اتصال به پنل ویندوز برقرار نشد؛ رویدادها محلی ذخیره می‌شوند و هنگام برقراری اتصال همگام‌سازی انجام می‌شود."
                        )
                    }
                    .setNegativeButton("انصراف", null)
                    .show()
            }
        }
    }

    private fun standalonePath() {
        step = 2
        val root = page("چند گوشی دارید؟", "تعداد گوشی‌هایی را که برای ثبت ورود و خروج این باشگاه در نظر گرفته‌اید مشخص کنید.", "مرحله ۲ از ۳")
        addPageContent(root, optionCard("یک گوشی", "تمام عملیات ورود و خروج روی همین گوشی انجام می‌شود.", "smartphone", true) {
            phoneCount = 1
            isPrimary = true
            standaloneRole()
        })
        addPageContent(root, optionCard("چند گوشی", "یک گوشی به‌عنوان سرور اصلی و بقیه به‌عنوان دستگاه‌های متصل در نظر گرفته می‌شوند.", "devices", false) { askPhoneCount() })
        addPageContent(root, info("حالت مستقل فعلاً فقط برای ورود و خروج است. مدیریت رختکن در این حالت ارائه نمی‌شود."))
        addPageContent(root, secondaryButton("بازگشت") { welcome() })
        show(root)
    }

    private fun askPhoneCount() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("2")
            setSelection(text.length)
            hint = "مثلاً ۳"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("تعداد کل گوشی‌ها")
            .setMessage("چند گوشی قرار است در این باشگاه استفاده شود؟ عددی بین ۲ تا ۲۰ وارد کنید.")
            .setView(input)
            .setPositiveButton("ادامه") { _, _ ->
                val count = input.text.toString().toIntOrNull()
                if (count == null || count !in 2..20) {
                    MaterialAlertDialogBuilder(this).setTitle("تعداد نامعتبر است")
                        .setMessage("لطفاً عددی بین ۲ تا ۲۰ وارد کنید.")
                        .setPositiveButton("تلاش دوباره") { _, _ -> askPhoneCount() }.show()
                } else {
                    phoneCount = count
                    chooseDeviceType()
                }
            }
            .setNegativeButton("انصراف", null).show()
    }

    private fun chooseDeviceType() {
        val root = page("این گوشی کدام است؟", "برای راه‌اندازی شبکه مستقل، ابتدا گوشی اصلی را انتخاب کنید. گوشی اصلی باید به‌صورت پایدار روشن و در دسترس باشد.", "مرحله ۳ از ۳")
        addPageContent(root, optionCard("گوشی اصلی (سرور)", "اطلاعات اعضا و وضعیت ورود و خروج روی این گوشی نگهداری می‌شود.", "server", true) {
            isPrimary = true
            standaloneRole()
        })
        addPageContent(root, optionCard("گوشی فرعی", "این گوشی باید به سرور اصلی متصل شود و اطلاعات را با آن همگام کند.", "smartphone", false) {
            MaterialAlertDialogBuilder(this).setTitle("اتصال گوشی فرعی هنوز آماده نیست")
                .setMessage("در نسخه فعلی، سرور محلی، اتصال گوشی‌های فرعی و همگام‌سازی چندگوشی پیاده‌سازی نشده‌اند. برای تست عملی، ابتدا گوشی اصلی را با حالت تک‌گوشی راه‌اندازی کنید. انتخاب گوشی فرعی در این نسخه تنظیمات قابل استفاده‌ای ایجاد نمی‌کند.")
                .setPositiveButton("متوجه شدم", null).show()
        })
        addPageContent(root, info("توجه: در نسخه فعلی فقط گوشی اصلی می‌تواند به‌صورت محلی کار کند. انتخاب چند گوشی، فعلاً برنامه‌ریزی تعداد دستگاه‌هاست و به معنی فعال بودن شبکه چندگوشی نیست."))
        addPageContent(root, secondaryButton("بازگشت") { standalonePath() })
        show(root)
    }

    private fun standaloneRole() {
        val root = page("قابلیت‌های این گوشی", "در حالت مستقل، گوشی اطلاعات تردد را به‌صورت محلی نگهداری می‌کند. نوع عملکرد را انتخاب کنید.", "تنظیم نقش دستگاه")
        addPageContent(root, optionCard("ورود و خروج", "با هر اسکن معتبر، وضعیت عضو بین داخل و خارج تغییر می‌کند.", "sync", true) {
            saveStandalone(DeviceRole.ENTRY_EXIT)
        })
        addPageContent(root, optionCard("فقط ورود", "این گوشی فقط رویداد ورود اعضا را ثبت می‌کند.", "login", false) {
            saveStandalone(DeviceRole.ENTRY_ONLY)
        })
        addPageContent(root, optionCard("فقط خروج", "این گوشی فقط رویداد خروج اعضا را ثبت می‌کند.", "logout", false) {
            saveStandalone(DeviceRole.EXIT_ONLY)
        })
        addPageContent(root, disabledCard("مدیریت رختکن", "در حالت مستقل پشتیبانی نمی‌شود. برای استفاده از رختکن باید پنل ویندوز و پروتکل سازگار در دسترس باشد."))
        addPageContent(root, secondaryButton("بازگشت") { if (phoneCount > 1) chooseDeviceType() else standalonePath() })
        show(root)
    }

    private fun saveStandalone(role: DeviceRole) {
        DeviceSetupStore.saveStandalone(this, role, phoneCount, isPrimary)
        val note = if (phoneCount > 1)
            "تعداد برنامه‌ریزی‌شده: $phoneCount گوشی. فعلاً فقط همین گوشی اصلی قابلیت ثبت محلی دارد؛ اتصال گوشی‌های دیگر هنوز پیاده‌سازی نشده است."
        else "حالت مستقل تک‌گوشی آماده راه‌اندازی است."
        saved("نقش «${role.title}» انتخاب شد. $note", "از این پس ورود و خروج اعضا با تشخیص چهره در همین دستگاه ثبت و نگهداری می‌شود.")
    }

    private fun saved(message: String, limitation: String) {
        MaterialAlertDialogBuilder(this).setTitle("تنظیمات ذخیره شد")
            .setMessage("$message\n\n$limitation")
            .setCancelable(false)
            .setPositiveButton("ورود به محیط اپ") { _, _ -> openKiosk() }
            .setNegativeButton("بازگشت به شروع") { _, _ ->
                DeviceSetupStore.clear(this)
                welcome()
            }.show()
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

    private fun openKiosk() {
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    private fun page(title: String, description: String, progress: String): LinearLayout {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(22), dp(22), dp(22), dp(28))
            setBackgroundColor(getColor(R.color.gymgate_background))
        }
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@SetupActivity).apply {
                text = "G"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.gymgate_on_primary))
                typeface = ResourcesCompat.getFont(this@SetupActivity, R.font.vazirmatn_black)
                background = androidx.appcompat.content.res.AppCompatResources.getDrawable(
                    this@SetupActivity, R.drawable.bg_brand_badge
                )
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            })
            addView(TextView(this@SetupActivity).apply {
                text = "GYMINFO  /  GYMGATE"
                textSize = 10f
                letterSpacing = .08f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(getColor(R.color.gymgate_muted))
                typeface = ResourcesCompat.getFont(this@SetupActivity, R.font.vazirmatn_black)
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }
            })
            addView(View(this@SetupActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(MaterialButton(this@SetupActivity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "ظاهر"
                isAllCaps = false
                textSize = 11f
                minWidth = 0
                minHeight = dp(36)
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(18)
                setPadding(dp(8), 0, dp(8), 0)
                backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
                setTextColor(getColor(R.color.gymgate_on_surface))
                strokeColor = android.content.res.ColorStateList.valueOf(getColor(R.color.gymgate_outline))
                strokeWidth = dp(1)
                icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(this@SetupActivity, R.drawable.ic_palette)
                iconTint = android.content.res.ColorStateList.valueOf(getColor(R.color.gymgate_accent))
                iconSize = dp(15)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                iconPadding = dp(4)
                setOnClickListener { showThemeSettings() }
            })
        })
        content.addView(TextView(this).apply {
            text = progress
            textSize = 11f
            setTextColor(getColor(R.color.gymgate_muted))
            setPadding(0, dp(22), 0, dp(4))
        })
        content.addView(TextView(this).apply {
            text = title
            textSize = 25f
            setTextColor(getColor(R.color.gymgate_on_background))
            typeface = ResourcesCompat.getFont(this@SetupActivity, R.font.vazirmatn_bold)
            setPadding(0, dp(4), 0, dp(6))
        })
        content.addView(TextView(this).apply {
            text = description
            textSize = 14.5f
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(getColor(R.color.gymgate_muted))
            setPadding(0, 0, 0, dp(16))
        })
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(
            content,
            android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL)
        )
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(getColor(R.color.gymgate_background))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(TextView(this@SetupActivity).apply {
                text = "GymGate  •  نسخهٔ 0.5.1"
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.gymgate_muted))
                setPadding(0, dp(8), 0, dp(4))
            })
        }
        return shell
    }

    private fun addPageContent(page: LinearLayout, child: View) {
        val scroll = page.getChildAt(0) as? ScrollView
        val content = scroll?.getChildAt(0) as? LinearLayout
        (content ?: page).addView(child)
    }

    private fun optionCard(title: String, subtitle: String, iconName: String, emphasized: Boolean, action: () -> Unit): View {
        val card = MaterialCardView(this).apply {
            radius = dp(22).toFloat()
            cardElevation = dp(1).toFloat()
            strokeColor = getColor(if (emphasized) R.color.gymgate_accent else R.color.gymgate_outline)
            strokeWidth = dp(if (emphasized) 2 else 1)
            setCardBackgroundColor(getColor(R.color.gymgate_surface))
            isClickable = true
            isFocusable = true
            rippleColor = android.content.res.ColorStateList.valueOf(
                (getColor(R.color.gymgate_accent) and 0x00FFFFFF) or 0x22000000
            )
            setOnClickListener { action() }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val icon = androidx.appcompat.widget.AppCompatImageView(this).apply {
            setImageDrawable(androidx.appcompat.content.res.AppCompatResources.getDrawable(this@SetupActivity, when (iconName) {
                "computer" -> R.drawable.ic_desktop_windows
                "smartphone" -> R.drawable.ic_smartphone
                "devices" -> R.drawable.ic_devices
                "server" -> R.drawable.ic_dns
                "login" -> R.drawable.ic_login
                "logout" -> R.drawable.ic_logout
                "sync" -> R.drawable.ic_sync
                "locker" -> R.drawable.ic_lock
                else -> R.drawable.ic_check_circle
            }))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(if (emphasized) R.color.gymgate_primary else R.color.gymgate_surface_secondary))
                cornerRadius = dp(14).toFloat()
            }
            setColorFilter(getColor(if (emphasized) R.color.gymgate_on_primary else R.color.gymgate_accent))
            scaleType = android.widget.ImageView.ScaleType.CENTER
            contentDescription = title
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        }
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(TextView(this@SetupActivity).apply {
                text = title
                textSize = 16f
                setTextColor(getColor(R.color.gymgate_on_surface))
                typeface = ResourcesCompat.getFont(this@SetupActivity, R.font.vazirmatn_bold)
            })
            addView(TextView(this@SetupActivity).apply {
                text = subtitle
                textSize = 12.5f
                setLineSpacing(dp(2).toFloat(), 1f)
                setTextColor(getColor(R.color.gymgate_muted))
                setPadding(0, dp(3), 0, 0)
            })
        }
        val arrow = androidx.appcompat.widget.AppCompatImageView(this).apply {
            setImageDrawable(androidx.appcompat.content.res.AppCompatResources.getDrawable(this@SetupActivity, R.drawable.ic_chevron_left))
            setColorFilter(getColor(if (emphasized) R.color.gymgate_accent else R.color.gymgate_muted))
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        }
        row.addView(icon)
        row.addView(labels)
        row.addView(arrow)
        card.addView(row)
        card.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        return card
    }

    private fun disabledCard(title: String, subtitle: String): View {
        val view = optionCard(title, subtitle, "locker", false) {
            MaterialAlertDialogBuilder(this).setTitle(title).setMessage(subtitle).setPositiveButton("متوجه شدم", null).show()
        }
        view.alpha = .58f
        return view
    }

    private fun info(message: String) = TextView(this).apply {
        text = message
        textSize = 12.5f
        setLineSpacing(dp(2).toFloat(), 1f)
        setTextColor(getColor(R.color.gymgate_muted))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(getColor(R.color.gymgate_surface_secondary))
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), getColor(R.color.gymgate_outline))
        }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
            bottomMargin = dp(14)
        }
    }

    private fun primaryButton(title: String, subtitle: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(6) }
        addView(MaterialButton(this@SetupActivity).apply {
            text = title
            isAllCaps = false
            minHeight = dp(54)
            cornerRadius = dp(18)
            textSize = 14f
            backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.gymgate_action))
            setTextColor(getColor(R.color.gymgate_on_action))
            icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(this@SetupActivity, R.drawable.ic_qr_code)
            iconTint = android.content.res.ColorStateList.valueOf(getColor(R.color.gymgate_on_action))
            iconSize = dp(19)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconPadding = dp(8)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        })
        addView(TextView(this@SetupActivity).apply {
            text = subtitle
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.gymgate_muted))
            setPadding(0, dp(8), 0, 0)
        })
    }

    private fun secondaryButton(title: String, action: () -> Unit) =
        MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = title
            isAllCaps = false
            minHeight = dp(48)
            cornerRadius = dp(16)
            textSize = 13f
            insetTop = 0
            insetBottom = 0
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
            setTextColor(getColor(R.color.gymgate_on_surface))
            strokeColor = android.content.res.ColorStateList.valueOf(getColor(R.color.gymgate_outline))
            strokeWidth = dp(1)
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private data class Pairing(val url: String, val token: String, val gymName: String, val lockerProtocol: String?)

    companion object {
        private val SUPPORTED_LOCKER_PROTOCOLS = emptySet<String>()
    }
}
