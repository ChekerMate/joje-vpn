package ir.joje.vpn

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import ir.joje.vpn.core.*
import kotlinx.coroutines.*
import java.net.URL

/** Persian RTL UI: core picker, config/subscription import, honest status. */
class MainActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val cores: Map<CoreType, VpnCore> = mapOf(
        CoreType.SING_BOX to SingBoxCore(),
        CoreType.WIREGUARD to WireGuardCore(),
        CoreType.OPENVPN to OpenVpnCore(),
    )
    private var selected: CoreType = CoreType.SING_BOX
    private lateinit var status: TextView
    private lateinit var input: EditText
    private var pendingProfile: Profile? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
        }
        root.addView(col)
        fun tv(text: String, size: Float = 15f, color: Int = Color.parseColor("#E6EDF3")) =
            TextView(this).apply { this.text = text; textSize = size; setTextColor(color); gravity = Gravity.START }
        fun btn(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text; setOnClickListener { onClick() }
        }

        col.addView(tv("🐣 جوجه VPN", 26f))
        col.addView(tv("یه برنامه، همه هسته‌های معروف — برای وقتی نت ملی شد.", 14f, Color.parseColor("#8B949E")))
        col.addView(tv("⚠️ صادقانه: WireGuard واقعی است. sing-box وقتی libbox در APK باشد داخل برنامه وصل می‌شود (بیلد CI) وگرنه کانفیگ آماده Karing می‌دهد. OpenVPN فعلاً اعتبارسنجی عمیق دارد. هیچ کانفیگ آماده‌ای داخل برنامه نیست.", 13f, Color.parseColor("#D29922")))

        col.addView(tv("هسته را انتخاب کن:", 17f))
        val group = RadioGroup(this)
        CoreType.values().forEach { core ->
            val rb = RadioButton(this).apply {
                text = "${core.fa} — ${core.desc}" + if (core.bundled) " ✅" else " (هسته بومی: به‌زودی)"
                setTextColor(Color.parseColor("#E6EDF3"))
                isChecked = core == selected
                setOnClickListener { selected = core }
            }
            group.addView(rb)
        }
        col.addView(group)

        col.addView(tv("کانفیگ یا لینک اشتراک را بچسبان:", 17f))
        input = EditText(this).apply {
            hint = "vless://…  یا  [Interface]…  یا  https://…/sub"
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            minLines = 4; gravity = Gravity.TOP or Gravity.START
            textDirection = android.view.View.TEXT_DIRECTION_LTR
        }
        col.addView(input)

        status = tv("آماده‌ام.", 14f, Color.parseColor("#3FB950"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(btn("بررسی کانفیگ") { check() })
        row.addView(btn("اتصال") { connect() })
        row.addView(btn("قطع") {
            scope.launch { status.text = cores[selected]!!.stop(this@MainActivity) }
        })
        col.addView(row)
        col.addView(status)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(btn("کاتالوگ موتورها") { status.text = EngineCatalog.render() })
        row2.addView(btn("اسکات: تست همه") { scout() })
        col.addView(row2)
        col.addView(tv("روش‌های اضطراری جدا (از قبل نصب کن): Psiphon، Lantern، Tor+Snowflake، Proton Stealth، Ceno.", 13f, Color.parseColor("#8B949E")))
        col.addView(tv("ایده چندموتوره از MLM VPN (توسعه‌دهنده اصلی: mlmvpn — github.com/mlmvpn/mlmvpn_android، GPLv3)؛ کدش کپی نشده، خودمان بازپیاده کردیم.", 12f, Color.parseColor("#8B949E")))
        setContentView(root)
    }

    private fun currentProfile(): Profile? {
        val raw = input.text.toString().trim()
        if (raw.isEmpty()) { status.text = "اول کانفیگ را بچسبان."; return null }
        val detected = ConfigParser.detect(raw)
        if (detected != null && detected != selected) {
            selected = detected
            status.text = "هسته خودکار انتخاب شد: ${detected.fa}"
        }
        return Profile(ConfigParser.nameOf(raw), selected, raw)
    }

    private fun check() {
        val raw = input.text.toString().trim()
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            status.text = "در حال گرفتن اشتراک…"
            scope.launch {
                val body = withContext(Dispatchers.IO) {
                    try { URL(raw).readText() } catch (e: Exception) { "ERR:${e.message}" }
                }
                if (body.startsWith("ERR:")) { status.text = "اشتراک گرفته نشد: ${body.drop(4)}"; return@launch }
                val links = ConfigParser.expandSubscription(body)
                if (links.isEmpty()) { status.text = "در اشتراک کانفیگی پیدا نشد."; return@launch }
                input.setText(links.first())
                status.text = "${links.size} کانفیگ پیدا شد؛ اولی انتخاب شد: ${ConfigParser.nameOf(links.first())}"
                check()
            }
            return
        }
        val p = currentProfile() ?: return
        status.text = when (p.core) {
            CoreType.SING_BOX -> try {
                if (p.raw.startsWith("{")) "JSON sing-box معتبر به نظر می‌رسد ✅"
                else { ConfigParser.singBoxConfig(p.raw); "کانفیگ sing-box ساخته شد ✅ (خروجی آماده Karing)" }
            } catch (e: Exception) { "کانفیگ خراب است: ${e.message}" }
            CoreType.WIREGUARD -> "کانفیگ WireGuard شناخته شد ✅ دکمه اتصال را بزن."
            CoreType.OPENVPN -> "فایل OpenVPN شناخته شد ✅ (هسته بومی به‌زودی)"
        }
    }

    /** Scout: test every config line / clean IP in the box, rank by real TCP latency. */
    private fun scout() {
        val lines = input.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) { status.text = "برای اسکات، چند کانفیگ یا آی‌پی تمیز (هر خط یکی) بچسبان."; return }
        status.text = "اسکات در حال تست ${lines.size} مورد روی خط خودت…"
        scope.launch {
            val results = withContext(Dispatchers.IO) {
                lines.mapNotNull { line ->
                    Scout.hostPortOf(line)?.let { (h, port) ->
                        Scout.test(ConfigParser.nameOf(line), h, port)
                    }
                }
            }
            status.text = if (results.isEmpty()) "هیچ کانفیگ/آی‌پی قابل تستی پیدا نشد."
                else "نتیجه اسکات (سریع‌ترین اول):\n" + Scout.rank(results)
        }
    }

    private fun connect() {
        val p = currentProfile() ?: return
        if (true) { // every core needs VpnService consent (sing-box TUN too)
            val consent = VpnService.prepare(this)
            if (consent != null) {
                pendingProfile = p
                @Suppress("DEPRECATION") startActivityForResult(consent, 1)
                return
            }
        }
        startCore(p)
    }

    private fun startCore(p: Profile) {
        status.text = "در حال اتصال با ${p.core.fa}…"
        scope.launch { status.text = cores[p.core]!!.start(this@MainActivity, p) }
    }

    @Deprecated("legacy")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1) {
            if (resultCode == RESULT_OK) pendingProfile?.let { startCore(it) }
            else status.text = "اجازه VPN داده نشد."
            pendingProfile = null
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
