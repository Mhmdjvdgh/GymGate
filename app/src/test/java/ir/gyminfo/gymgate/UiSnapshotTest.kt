package ir.gyminfo.gymgate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "fa-rIR-w411dp-h891dp-xxhdpi")
class UiSnapshotTest {
    private val outputDir = File(System.getProperty("user.dir"), "build/outputs/ui-snapshots")

    @Test
    fun captureSetupFlow() {
        val controller = Robolectric.buildActivity(SetupActivity::class.java).setup()
        val activity = controller.get()
        idleAnimations(activity)
        renderActivity(activity, "01_setup_welcome.png")

        clickText(activity, "بدون کامپیوتر")
        idleAnimations(activity)
        renderActivity(activity, "02_setup_standalone_count.png")

        clickText(activity, "یک گوشی")
        idleAnimations(activity)
        renderActivity(activity, "03_setup_standalone_role.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w411dp-h891dp-night-xxhdpi")
    fun captureSetupDark() {
        val controller = Robolectric.buildActivity(SetupActivity::class.java).setup()
        val activity = controller.get()
        idleAnimations(activity)
        renderActivity(activity, "04_setup_welcome_dark.png")
    }

    @Test
    fun captureMainLight() {
        renderMain("05_main_light.png")
    }

    @Test
    @Config(qualifiers = "fa-rIR-w411dp-h891dp-night-xxhdpi")
    fun captureMainDark() {
        renderMain("06_main_dark.png")
    }

    private fun renderMain(fileName: String) {
        val base = ApplicationProvider.getApplicationContext<android.content.Context>()
        val themed = ContextThemeWrapper(base, R.style.AppTheme)
        val root = LayoutInflater.from(themed).inflate(R.layout.activity_main, null) as ViewGroup
        root.findViewById<TextView>(R.id.headerSubtitle).text = "باشگاه نمونه • ورود و خروج"
        root.findViewById<TextView>(R.id.faceStatus).text = "عضو شناسایی شد"
        root.findViewById<TextView>(R.id.memberStatus).text = "خوش آمدی علی رضایی  •  ورود ثبت شد  •  تطبیق ۸۳٪"
        root.findViewById<TextView>(R.id.attendanceSummary).text = "امروز: ۱۲ ورود • ۹ خروج • ۳ نفر داخل  ‹ گزارش"
        root.findViewById<TextView>(R.id.serverStatus).text = "پنل ویندوز متصل"
        root.findViewById<TextView>(R.id.batteryStatus).text = "باتری: ۸۷%  •  در حال شارژ"
        renderView(root, fileName, background = if (isNight(themed)) 0xFF0A0A0C.toInt() else 0xFFF5F5F7.toInt())
    }

    private fun isNight(context: android.content.Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun idleAnimations(activity: SetupActivity) {
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        content.getChildAt(0)?.let {
            it.alpha = 1f
            it.translationY = 0f
            it.animate().cancel()
        }
    }

    private fun renderActivity(activity: SetupActivity, fileName: String) {
        val root = activity.window.decorView
        val dm = activity.resources.displayMetrics
        renderView(root, fileName, dm.widthPixels, dm.heightPixels, background = if (isNight(activity)) 0xFF0A0A0C.toInt() else 0xFFF5F5F7.toInt())
    }

    private fun renderView(root: View, fileName: String, width: Int = 0, height: Int = 0, background: Int = Color.WHITE) {
        val dm = ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics
        val w = if (width > 0) width else dm.widthPixels
        val h = if (height > 0) height else dm.heightPixels
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(background)
        root.draw(canvas)
        outputDir.mkdirs()
        FileOutputStream(File(outputDir, fileName)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun clickText(activity: SetupActivity, text: String) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val target = findText(root, text) ?: error("Text not found: $text")
        var view: View? = target
        while (view != null && !view.isClickable) view = view.parent as? View
        (view ?: error("No clickable ancestor for: $text")).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun findText(view: View, text: String): View? {
        if (view is TextView && view.text.toString() == text) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findText(view.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }
}
