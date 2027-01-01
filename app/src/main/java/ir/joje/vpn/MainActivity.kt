package ir.joje.vpn

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.TrafficStats
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import ir.joje.vpn.core.*
import kotlinx.coroutines.*
import java.net.URL

/**
 * v0.5.0 — ExpressVPN-style home screen (Joje's screenshot «ظاهر اکسپرس کپی کردم»):
 * black bg, dark map backdrop with highlighted selected country (teal when
 * connected), «محافظت شده 🔒 | timer» top bar, huge teal ring power button
 * with glow, pink-purple «کمترین پینگ» banner (runs Scout, picks lowest),
 * selected-config card with flag, engine / protection-time cards, real
 * download/upload speed cards (TrafficStats deltas), bottom nav
 * VPN/موتورها/تست سرعت/راهنما/پروفایل mapped to existing pages.
 * Persian RTL, Views only (light for Galaxy A21s), cores/config logic untouched.
 * Built-in configs: assets/private conf files only in Joje's private build;
 * public build ships none. Never log config contents.
 */
class MainActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val cores: Map<CoreType, VpnCore> = mapOf(
        CoreType.SING_BOX to SingBoxCore(),
        CoreType.WIREGUARD to WireGuardCore(),
        CoreType.OPENVPN to OpenVpnCore(),
        CoreType.FIREFOX to FirefoxCore(),
    )
    private var selected: CoreType = CoreType.WIREGUARD
    private var connected = false
    private var connecting = false
    private var startedAt = 0L
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var topState: TextView
    private lateinit var timer: TextView
    private lateinit var protectTime: TextView
    private lateinit var connectBtn: TextView
    private lateinit var mapView: MapView
    private lateinit var selCardText: TextView
    private lateinit var engineCardText: TextView
    private lateinit var downSpeed: TextView
    private lateinit var upSpeed: TextView
    private lateinit var downTotal: TextView
    private lateinit var upTotal: TextView
    private lateinit var input: EditText
    private lateinit var pages: FrameLayout
    private val pageViews = mutableListOf<View>()
    private val navBtns = mutableListOf<TextView>()
    private var pendingProfile: Profile? = null
    private var builtin: List<Pair<String, String>> = emptyList()
    private var selectedProfile: Profile? = null
    private var imported: List<Profile> = emptyList()
    private lateinit var importedBox: LinearLayout
    private lateinit var diagView: TextView
    private var baseRx = 0L; private var baseTx = 0L
    private var lastRx = 0L; private var lastTx = 0L; private var lastTickMs = 0L

    companion object {
        val BG = Color.parseColor("#000000")
        val CARD = Color.parseColor("#141414")
        val CARD2 = Color.parseColor("#1C1C1E")
        val BORDER = Color.parseColor("#2A2A2C")
        val TEAL = Color.parseColor("#1DE9B6")
        val TEAL_DIM = Color.parseColor("#0E5F4D")
        val PINK = Color.parseColor("#E91E63")
        val PURPLE = Color.parseColor("#7B1FA2")
        val GOLD = Color.parseColor("#FFB800")
        val CYAN = Color.parseColor("#00E5FF")
        val AMBER = Color.parseColor("#F59E0B")
        val SNOW = Color.parseColor("#F8FAFC")
        val GRAY = Color.parseColor("#9E9E9E")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun card(bg: Int = CARD, radius: Float = 18f, stroke: Int = BORDER): GradientDrawable =
        GradientDrawable().apply { setColor(bg); cornerRadius = dp(radius.toInt()).toFloat(); setStroke(dp(1), stroke) }
    private fun tv(text: String, size: Float = 15f, color: Int = SNOW, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun pill(text: String, bg: Int, fg: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 15f; setTextColor(fg); gravity = Gravity.CENTER
        background = card(bg, 14f, bg); setPadding(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { onClick() }
    }
    private fun spacer(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(-1, dp(h)) }

    private fun flagOf(name: String): String = when {
        name.contains("هلند") || name.contains("nl", true) || name.contains("netherlands", true) -> "🇳🇱"
        name.contains("آمریکا") || name.contains("us", true) || name.contains("america", true) -> "🇺🇸"
        name.contains("ژاپن") || name.contains("jp", true) || name.contains("japan", true) -> "🇯🇵"
        name.contains("سوئد") || name.contains("sweden", true) -> "🇸🇪"
        name.contains("آلمان") || name.contains("germany", true) -> "🇩🇪"
        else -> "🌐"
    }
    private fun countryOf(name: String): String = when {
        name.contains("هلند") -> "هلند"; name.contains("آمریکا") -> "آمریکا"
        name.contains("ژاپن") -> "ژاپن"; name.contains("سوئد") -> "سوئد"
        else -> name
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        builtin = loadBuiltin()
        if (builtin.isNotEmpty()) {
            selected = CoreType.WIREGUARD
            selectedProfile = Profile(builtin.first().first, CoreType.WIREGUARD, builtin.first().second)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        pages = FrameLayout(this)
        root.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        pageViews += homePage(); pageViews += enginesPage(); pageViews += scoutPage()
        pageViews += guidePage(); pageViews += profilePage()
        pageViews.forEach { pages.addView(it) }

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.parseColor("#0A0A0A"))
            setPadding(dp(4), dp(6), dp(4), dp(10))
        }
        listOf("⏻\nVPN", "★\nموتورها", "◔\nتست سرعت", "؟\nراهنما", "👤\nپروفایل").forEachIndexed { i, label ->
            val b = tv(label, 13f, GRAY, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener { showPage(i) }
            }
            navBtns += b; nav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        showPage(0)
        refreshHome()
        if (builtin.isNotEmpty())
            status.text = "${builtin.size} کانفیگ پروتون داخل برنامه آماده‌ست؛ دکمه پاور رو بزن یا «کمترین پینگ» رو تست کن."
    }

    private fun refreshDiag() {
        if (::diagView.isInitialized)
            diagView.text = (if (DiagLog.lastError.isNotEmpty()) "آخرین خطا: ${DiagLog.lastError}\n\n" else "") + DiagLog.dump()
    }

    private fun showPage(i: Int) {
        if (i == 3) refreshDiag()
        pageViews.forEachIndexed { idx, v -> v.visibility = if (idx == i) View.VISIBLE else View.GONE }
        navBtns.forEachIndexed { idx, b ->
            b.setTextColor(if (idx == i) SNOW else GRAY)
            b.background = if (idx == i) card(Color.parseColor("#2A0E1E"), 20f, Color.parseColor("#2A0E1E")) else null
        }
    }

    private fun scroll(col: LinearLayout) = ScrollView(this).apply { setBackgroundColor(BG); addView(col) }
    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(24))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun homePage(): View {
        val col = column()
        // Top: محافظت شده 🔒 | timer
        topState = tv("محافظت نشده 🔓", 19f, SNOW, true).apply { gravity = Gravity.CENTER }
        timer = tv("00:00:00", 17f, GRAY, true).apply { gravity = Gravity.CENTER }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        top.addView(topState); top.addView(tv("  |  ", 17f, GRAY)); top.addView(timer)
        col.addView(top); col.addView(spacer(4))

        // Map backdrop + power button overlaid
        val stage = FrameLayout(this)
        mapView = MapView(this)
        stage.addView(mapView, FrameLayout.LayoutParams(-1, dp(330)))
        connectBtn = tv("⏻", 64f, TEAL, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.parseColor("#050505"))
                setStroke(dp(5), TEAL)
            }
            setShadowLayer(dp(18).toFloat(), 0f, 0f, TEAL)
            setOnClickListener { if (connected || connecting) disconnect() else connect() }
        }
        stage.addView(connectBtn, FrameLayout.LayoutParams(dp(150), dp(150), Gravity.CENTER).apply {
            topMargin = dp(70)
        })
        col.addView(stage)
        status = tv("آماده‌ام؛ کانفیگ انتخاب کن و وصل شو.", 13f, GRAY).apply { gravity = Gravity.CENTER }
        col.addView(status); col.addView(spacer(12))

        // کمترین پینگ banner
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, intArrayOf(PINK, PURPLE)).apply {
                cornerRadius = dp(18).toFloat()
            }
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setOnClickListener { lowestPing() }
        }
        banner.addView(tv("⚡ کمترین پینگ", 19f, SNOW, true))
        banner.addView(tv("در حال جستجوی کمترین پینگ واقعی… (اسکات روی خط خودت)", 13f, Color.parseColor("#F8BBD0")))
        col.addView(banner); col.addView(spacer(12))

        // Selected config card
        val sel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = card(CARD, 18f); setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { showPage(4) }
        }
        selCardText = tv("", 16f, SNOW, true)
        sel.addView(selCardText, LinearLayout.LayoutParams(0, -2, 1f))
        sel.addView(tv("‹", 26f, GRAY, true))
        col.addView(sel); col.addView(spacer(12))

        // Engine + protection time
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val eng = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = card(CARD, 18f)
            setPadding(dp(16), dp(14), dp(16), dp(14)); setOnClickListener { showPage(1) }
        }
        eng.addView(tv("موتور اتصال  ‹", 14f, GRAY))
        engineCardText = tv("", 16f, SNOW, true); eng.addView(engineCardText)
        val prot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = card(CARD, 18f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        prot.addView(tv("زمان محافظت", 14f, GRAY))
        protectTime = tv("00:00:00", 18f, SNOW, true); prot.addView(protectTime)
        prot.addView(tv("▂▅▃▇▂", 14f, PINK))
        row1.addView(eng, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
        row1.addView(prot, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row1); col.addView(spacer(12))

        // Download / upload (real TrafficStats)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun speedCard(title: String, icon: String): Triple<LinearLayout, TextView, TextView> {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = card(CARD, 18f)
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            c.addView(tv("$icon $title", 14f, GRAY))
            val sp = tv("0 KB/s", 20f, SNOW, true); c.addView(sp)
            c.addView(tv("╱╲___╱╲", 13f, PINK))
            val tot = tv("0 KB", 13f, GRAY); c.addView(tot)
            return Triple(c, sp, tot)
        }
        val (dc, ds, dt) = speedCard("دانلود", "⬇"); downSpeed = ds; downTotal = dt
        val (uc, us, ut) = speedCard("آپلود", "⬆"); upSpeed = us; upTotal = ut
        row2.addView(dc, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
        row2.addView(uc, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row2); col.addView(spacer(10))
        col.addView(tv("سرعت‌ها واقعی‌اند (ترافیک کل گوشی از لحظه اتصال). v0.5.0 🐣", 12f, GRAY).apply { gravity = Gravity.CENTER })
        return scroll(col)
    }

    private fun refreshHome() {
        val p = selectedProfile
        selCardText.text = if (p == null) "کانفیگ انتخاب‌شده\n— هنوز انتخاب نشده —"
            else "کانفیگ انتخاب‌شده · ${countryOf(p.name)}\n${flagOf(p.name)} ${p.name}"
        engineCardText.text = "متصل با: ${selected.fa}"
        mapView.country = p?.name ?: ""
        mapView.connected = connected
        mapView.invalidate()
    }

    private fun enginesPage(): View {
        val col = column()
        col.addView(tv("★ موتورها", 20f, SNOW, true)); col.addView(spacer(10))
        val engines = listOf(
            Triple(CoreType.SING_BOX, "sing-box", "BPB / VLESS / Trojan / Hysteria2 — هسته بومی داخل APK"),
            Triple(CoreType.WIREGUARD, "WireGuard", "سریع — پروتون آماده"),
            Triple(CoreType.OPENVPN, "OpenVPN", "فایل .ovpn (هسته بومی مرحله بعد)"),
            Triple(CoreType.FIREFOX, "🦊 فایرفاکس VPN", "حساب فایرفاکس · ۵۰ گیگ/ماه · هسته در حال اتصال (arman-vpn-client)"),
        )
        val cards = mutableListOf<TextView>()
        engines.forEach { (core, name, desc) ->
            val c = tv("$name\n$desc", 15f, SNOW, true).apply {
                setPadding(dp(16), dp(16), dp(16), dp(16))
                setOnClickListener {
                    selected = core
                    cards.forEach { it.background = card(CARD, 16f) }
                    background = card(CARD2, 16f, TEAL)
                    refreshHome(); showPage(0)
                    status.text = "موتور انتخاب شد: $name"
                }
            }
            c.background = if (core == selected) card(CARD2, 16f, TEAL) else card(CARD, 16f)
            cards += c; col.addView(c); col.addView(spacer(10))
        }
        col.addView(tv("WARP و Xray: مرحله‌های بعدی.", 13f, GRAY)); col.addView(spacer(16))
        // Firefox account sign-in UI (Joje signs in himself; no credentials copied)
        col.addView(tv("🦊 ورود حساب فایرفاکس", 17f, SNOW, true)); col.addView(spacer(8))
        col.addView(tv(
            if (FirefoxCore.isBundled()) "هسته فایرفاکس داخل برنامه است؛ ورود با ایمیل/کد در داشبورد محلی هسته انجام می‌شود."
            else "هسته Go فایرفاکس هنوز داخل این APK نیست (حدود ۱۵ تا ۲۵ مگ اضافه می‌کند)؛ ایمیلت را ذخیره کن تا وقتی هسته آمد آماده باشد. اتصال جعلی نمی‌سازم.",
            13f, GRAY)); col.addView(spacer(10))
        val prefs = getSharedPreferences("joje", MODE_PRIVATE)
        val ffEmail = EditText(this).apply {
            hint = "ایمیل حساب فایرفاکس"; setText(prefs.getString("firefox_email", ""))
            setTextColor(SNOW); setHintTextColor(GRAY); textDirection = View.TEXT_DIRECTION_LTR
            background = card(CARD, 16f); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(ffEmail); col.addView(spacer(10))
        col.addView(pill("ذخیره ایمیل و ورود", CARD2, TEAL) {
            val em = ffEmail.text.toString().trim()
            if (!em.contains("@")) { status.text = "ایمیل فایرفاکس را درست وارد کن."; showPage(0); return@pill }
            prefs.edit().putString("firefox_email", em).apply()
            DiagLog.log("Firefox: ایمیل حساب ذخیره شد (خود ایمیل لاگ نمی‌شود)")
            selected = CoreType.FIREFOX; refreshHome(); showPage(0)
            if (FirefoxCore.isBundled()) connectWith(Profile("فایرفاکس VPN", CoreType.FIREFOX, ""))
            else status.text = "🦊 ایمیل ذخیره شد. هسته فایرفاکس در حال اتصال است — " + FirefoxCore.NEXT_STEP
        })
        col.addView(spacer(12))
        val out = tv("", 13f, GRAY)
        col.addView(pill("کاتالوگ کامل موتورها", CARD2, TEAL) { out.text = EngineCatalog.render() })
        col.addView(spacer(12)); col.addView(out)
        return scroll(col)
    }

    private fun scoutPage(): View {
        val col = column()
        col.addView(tv("◔ تست سرعت / اسکات", 20f, SNOW, true)); col.addView(spacer(8))
        col.addView(tv("همه کانفیگ‌های آماده و خط‌های صفحه پروفایل روی خط خودت تست و رتبه‌بندی می‌شوند؛ سریع‌ترین انتخاب می‌شود.", 14f, GRAY))
        col.addView(spacer(16))
        val out = tv("", 14f, SNOW)
        col.addView(pill("تست همه و انتخاب سریع‌ترین", TEAL, Color.BLACK) { lowestPing(out) })
        col.addView(spacer(16)); col.addView(out)
        return scroll(col)
    }

    private fun guidePage(): View {
        val col = column()
        col.addView(tv("؟ راهنما", 20f, SNOW, true)); col.addView(spacer(10))
        col.addView(tv(
            "۱) دکمه پاور وسط صفحه = اتصال/قطع.\n" +
            "۲) بنر «کمترین پینگ» همه کانفیگ‌ها را روی خط خودت تست می‌کند و سریع‌ترین را انتخاب می‌کند.\n" +
            "۳) کارت کانفیگ انتخاب‌شده → صفحه پروفایل برای عوض کردن کانفیگ یا چسباندن کانفیگ خودت.\n" +
            "۴) موتورها: sing-box برای BPB/VLESS، WireGuard برای پروتون، OpenVPN برای فایل .ovpn.\n" +
            "۵) روش‌های اضطراری جدا (از قبل نصب کن): Psiphon، Lantern، Tor+Snowflake، Proton Stealth، Ceno.\n\n" +
            "ایده چندموتوره از MLM VPN (mlmvpn، GPLv3)؛ ظاهر صفحه خانه به سبک اسکرین‌شات جوجه.",
            14f, SNOW))
        col.addView(spacer(20))
        col.addView(tv("🩺 لاگ تشخیصی (برای فرستادن خطای دقیق)", 17f, SNOW, true)); col.addView(spacer(8))
        diagView = tv("", 12f, GRAY).apply {
            background = card(CARD, 14f); setPadding(dp(14), dp(12), dp(14), dp(12))
            textDirection = View.TEXT_DIRECTION_LTR
        }
        col.addView(diagView); col.addView(spacer(10))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(pill("تازه‌سازی لاگ", CARD2, TEAL) { refreshDiag() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(pill("کپی لاگ", TEAL, Color.BLACK) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("joje-vpn-log", DiagLog.dump()))
            status.text = "لاگ کپی شد ✅ برای میوز بفرستش."
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row)
        return scroll(col)
    }

    private fun profilePage(): View {
        val col = column()
        col.addView(tv("👤 پروفایل و کانفیگ‌ها", 20f, SNOW, true)); col.addView(spacer(10))
        if (builtin.isEmpty()) {
            col.addView(tv("کانفیگ آماده‌ای داخل این نسخه نیست؛ پایین کانفیگ خودت را بچسبان.", 14f, GRAY))
        } else builtin.forEach { (name, raw) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = card(CARD, 16f); setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            item.addView(tv("${flagOf(name)} $name\nWireGuard — پروتون", 15f, SNOW, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(pill("انتخاب و اتصال", TEAL, Color.BLACK) {
                selected = CoreType.WIREGUARD
                selectedProfile = Profile(name, CoreType.WIREGUARD, raw)
                refreshHome(); showPage(0); connectWith(selectedProfile!!)
            })
            col.addView(item); col.addView(spacer(10))
        }
        importedBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(importedBox)
        col.addView(spacer(8))
        col.addView(tv("کانفیگ یا لینک اشتراک خودت (BPB)", 17f, SNOW, true)); col.addView(spacer(10))
        input = EditText(this).apply {
            hint = "vless://…  یا  [Interface]…  یا  https://…/sub"
            setTextColor(SNOW); setHintTextColor(GRAY); minLines = 4
            gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_LTR
            background = card(CARD, 16f); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(input); col.addView(spacer(12))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(pill("بررسی", CARD2, TEAL) { check() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(pill("اتصال", TEAL, Color.BLACK) { showPage(0); connect() }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row); col.addView(spacer(20))

        col.addView(tv("⚙️ تنظیمات", 17f, SNOW, true)); col.addView(spacer(10))
        val prefs = getSharedPreferences("joje", MODE_PRIVATE)
        listOf(
            "kill_switch" to "Kill Switch (قطع اینترنت هنگام قطع VPN)",
            "auto_connect" to "اتصال خودکار هنگام باز شدن برنامه",
            "iran_direct" to "مسیریابی هوشمند ایران (.ir مستقیم)",
        ).forEach { (key, label) ->
            val sw = Switch(this).apply {
                text = label; setTextColor(SNOW); textSize = 15f
                isChecked = prefs.getBoolean(key, key == "iran_direct")
                setPadding(dp(16), dp(14), dp(16), dp(14)); background = card(CARD, 16f)
                setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
            }
            col.addView(sw); col.addView(spacer(10))
        }
        col.addView(tv("این سوییچ‌ها فعلاً ذخیره می‌شوند؛ اعمال کاملشان در هسته مرحله بعد است.", 12f, GRAY))
        return scroll(col)
    }

    private fun loadBuiltin(): List<Pair<String, String>> = try {
        val names = assets.list("private")?.filter { it.endsWith(".conf") }?.sorted() ?: emptyList()
        names.map { file ->
            val label = when {
                file.contains("nl", true) -> "پروتون هلند"
                file.contains("us", true) -> "پروتون آمریکا"
                file.contains("jp", true) -> "پروتون ژاپن"
                else -> "پروتون ${file.removeSuffix(".conf")}"
            }
            label to assets.open("private/$file").bufferedReader().readText()
        }
    } catch (e: Exception) { emptyList() }

    private fun setState(state: String) {
        when (state) {
            "connecting" -> {
                connectBtn.setTextColor(AMBER)
                connectBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.parseColor("#050505")); setStroke(dp(5), AMBER)
                }
                connectBtn.setShadowLayer(dp(18).toFloat(), 0f, 0f, AMBER)
                topState.text = "در حال اتصال… ⏳"
            }
            "connected" -> {
                connectBtn.setTextColor(TEAL)
                connectBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.parseColor("#04150F")); setStroke(dp(5), TEAL)
                }
                connectBtn.setShadowLayer(dp(22).toFloat(), 0f, 0f, TEAL)
                topState.text = "محافظت شده 🔒"
            }
            else -> {
                connectBtn.setTextColor(TEAL_DIM)
                connectBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.parseColor("#050505")); setStroke(dp(5), TEAL_DIM)
                }
                connectBtn.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                topState.text = "محافظت نشده 🔓"
            }
        }
        refreshHome()
    }

    private fun fmtBytes(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format("%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format("%.1f MB", b / 1048576.0)
        else -> String.format("%.2f GB", b / 1073741824.0)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (connected) {
                val s = (System.currentTimeMillis() - startedAt) / 1000
                val t = String.format("%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
                timer.text = t; protectTime.text = t
                val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes()
                val now = System.currentTimeMillis()
                if (rx >= 0 && tx >= 0 && lastTickMs > 0) {
                    val dt = (now - lastTickMs) / 1000.0
                    if (dt > 0) {
                        downSpeed.text = fmtBytes(((rx - lastRx) / dt).toLong().coerceAtLeast(0)) + "/s"
                        upSpeed.text = fmtBytes(((tx - lastTx) / dt).toLong().coerceAtLeast(0)) + "/s"
                    }
                    downTotal.text = fmtBytes((rx - baseRx).coerceAtLeast(0))
                    upTotal.text = fmtBytes((tx - baseTx).coerceAtLeast(0))
                }
                lastRx = rx; lastTx = tx; lastTickMs = now
                handler.postDelayed(this, 1000)
            }
        }
    }

    /** Banner / speed-test: Scout all known configs, pick lowest ping. */
    private fun lowestPing(out: TextView? = null) {
        val candidates = mutableListOf<Profile>()
        builtin.forEach { candidates += Profile(it.first, CoreType.WIREGUARD, it.second) }
        candidates += imported
        if (::input.isInitialized) input.text.toString().lines().map { it.trim() }
            .filter { it.isNotEmpty() }.forEach { line ->
                val core = ConfigParser.detect(line) ?: selected
                candidates += Profile(ConfigParser.nameOf(line), core, line)
            }
        if (candidates.isEmpty()) { status.text = "کانفیگی برای تست پینگ نیست."; out?.text = status.text; return }
        status.text = "⚡ در حال جستجوی کمترین پینگ واقعی… (${candidates.size} کانفیگ)"
        out?.text = status.text
        scope.launch {
            val scored = withContext(Dispatchers.IO) {
                candidates.mapNotNull { p ->
                    Scout.hostPortOf(p.raw)?.let { (h, port) -> p to Scout.test(p.name, h, port) }
                }
            }
            val best = scored.filter { it.second.ms != null }.minByOrNull { it.second.ms!! }
            val ranking = Scout.rank(scored.map { it.second })
            if (best == null) {
                status.text = "هیچ‌کدام جواب ندادند؛ اینترنت یا کانفیگ‌ها رو چک کن."
            } else {
                selectedProfile = best.first; selected = best.first.core
                status.text = "⚡ کمترین پینگ: ${flagOf(best.first.name)} ${best.first.name} — ${best.second.ms}ms. دکمه پاور رو بزن."
                refreshHome()
            }
            out?.text = "سریع‌ترین اول:\n$ranking"
            if (out == null) showPage(0)
        }
    }

    private fun currentProfile(): Profile? {
        val raw = if (::input.isInitialized) input.text.toString().trim() else ""
        if (raw.isEmpty()) {
            selectedProfile?.let { return it }
            status.text = "اول از صفحه پروفایل یکی را انتخاب کن یا کانفیگ بچسبان."; return null
        }
        val detected = ConfigParser.detect(raw)
        if (detected == null) {
            val m = "این متن شناخته نشد؛ یا لینک اشتراک BPB (https://…) بده، یا کانفیگ vless/trojan، یا فایل WireGuard."
            status.text = "❌ $m"; DiagLog.error(m); showPage(0); return null
        }
        selected = detected
        return Profile(ConfigParser.nameOf(raw), selected, raw).also { selectedProfile = it; refreshHome() }
    }

    /** Fetch + import a BPB/panel subscription: all links imported,
     *  fastest auto-selected; sing-box JSON used directly. Persian errors. */
    private fun importSubscription(url: String, thenConnect: Boolean) {
        status.text = "در حال دانلود اشتراک BPB…"; showPage(0)
        scope.launch {
            val r = withContext(Dispatchers.IO) { ConfigParser.fetchSubscription(url) }
            when {
                r.errorFa != null -> { status.text = "❌ ${r.errorFa}"; DiagLog.error(r.errorFa) }
                r.singBoxJson != null -> {
                    val p = Profile("اشتراک BPB (sing-box)", CoreType.SING_BOX, r.singBoxJson)
                    imported = listOf(p); selectedProfile = p; selected = CoreType.SING_BOX
                    renderImported(); refreshHome()
                    status.text = "✅ اشتراک BPB به‌صورت کانفیگ sing-box وارد شد."
                    if (thenConnect) connectWith(p)
                }
                r.links.isNotEmpty() -> {
                    imported = r.links.map { Profile(ConfigParser.nameOf(it), CoreType.SING_BOX, it) }
                    renderImported()
                    status.text = "✅ ${imported.size} کانفیگ از اشتراک وارد شد؛ کمترین پینگ را پیدا می‌کنم…"
                    lowestPing()
                    if (thenConnect) {
                        // give Scout a moment, then connect the selected one
                        delay(6000)
                        if (!connected && !connecting) selectedProfile?.let { connectWith(it) }
                    }
                }
            }
        }
    }

    private fun renderImported() {
        if (!::importedBox.isInitialized) return
        importedBox.removeAllViews()
        if (imported.isEmpty()) return
        importedBox.addView(tv("کانفیگ‌های واردشده از اشتراک (${imported.size})", 16f, SNOW, true))
        importedBox.addView(spacer(8))
        imported.take(30).forEach { p ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = card(CARD, 16f); setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            item.addView(tv("${flagOf(p.name)} ${p.name}", 14f, SNOW, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(pill("اتصال", TEAL, Color.BLACK) {
                selectedProfile = p; selected = p.core; refreshHome(); showPage(0); connectWith(p)
            })
            importedBox.addView(item); importedBox.addView(spacer(8))
        }
    }

    private fun check() {
        val raw = input.text.toString().trim()
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            importSubscription(raw, thenConnect = false); return
        }
        val p = currentProfile() ?: return
        showPage(0)
        status.text = when (p.core) {
            CoreType.SING_BOX -> try {
                if (p.raw.startsWith("{")) "JSON sing-box معتبر به نظر می‌رسد ✅"
                else { ConfigParser.singBoxConfig(p.raw); "کانفیگ sing-box ساخته شد ✅" }
            } catch (e: Exception) { "کانفیگ خراب است: ${DiagLog.safe(e.message)}" }
            CoreType.WIREGUARD -> "کانفیگ WireGuard شناخته شد ✅ دکمه پاور را بزن."
            CoreType.OPENVPN -> "فایل OpenVPN شناخته شد ✅ (هسته بومی به‌زودی)"
            CoreType.FIREFOX -> "موتور فایرفاکس از صفحه موتورها وارد حساب می‌شود."
        }
        DiagLog.log("بررسی کانفیگ: ${status.text}")
    }

    private fun connect() {
        val raw = if (::input.isInitialized) input.text.toString().trim() else ""
        if ((raw.startsWith("http://") || raw.startsWith("https://")) && imported.isEmpty()) {
            importSubscription(raw, thenConnect = true); return
        }
        currentProfile()?.let { connectWith(it) }
    }

    private fun connectWith(p: Profile) {
        selectedProfile = p; selected = p.core; refreshHome()
        val consent = VpnService.prepare(this)
        if (consent != null) {
            pendingProfile = p
            @Suppress("DEPRECATION") startActivityForResult(consent, 1)
            return
        }
        startCore(p)
    }

    private fun startCore(p: Profile) {
        connecting = true; setState("connecting")
        status.text = "در حال اتصال با ${p.core.fa} — ${p.name}…"
        scope.launch {
            val result = cores[p.core]!!.start(this@MainActivity, p)
            status.text = result
            DiagLog.log("نتیجه اتصال ${p.core.fa}: ${DiagLog.safe(result)}")
            connecting = false
            connected = cores[p.core]!!.state == CoreState.RUNNING
            if (connected) {
                startedAt = System.currentTimeMillis()
                baseRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0)
                baseTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0)
                lastRx = baseRx; lastTx = baseTx; lastTickMs = System.currentTimeMillis()
                setState("connected"); handler.post(tick)
            } else setState("idle")
        }
    }

    private fun disconnect() {
        scope.launch {
            val core = selectedProfile?.core ?: selected
            status.text = cores[core]!!.stop(this@MainActivity)
            connected = false; connecting = false; setState("idle")
            timer.text = "00:00:00"; protectTime.text = "00:00:00"
            downSpeed.text = "0 KB/s"; upSpeed.text = "0 KB/s"
        }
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

    override fun onDestroy() { scope.cancel(); handler.removeCallbacks(tick); super.onDestroy() }

    /** Simplified dark map silhouette (Europe-centred, like the screenshot):
     *  grey land blobs, selected country highlighted teal when connected,
     *  dashed pink arc + glowing dot. Pure Canvas — no assets, light. */
    class MapView(ctx: Context) : View(ctx) {
        var country: String = ""
        var connected: Boolean = false
        private val land = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E1E20") }
        private val landStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#333336"); style = Paint.Style.STROKE; strokeWidth = 2f
        }
        private val hi = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E91E63"); style = Paint.Style.STROKE; strokeWidth = 3f
            pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1DE9B6") }

        private fun blob(c: Canvas, w: Float, h: Float, pts: FloatArray, paint: Paint) {
            val p = Path()
            p.moveTo(pts[0] * w, pts[1] * h)
            var i = 2
            while (i < pts.size) { p.lineTo(pts[i] * w, pts[i + 1] * h); i += 2 }
            p.close(); c.drawPath(p, paint); c.drawPath(p, landStroke)
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val w = width.toFloat(); val h = height.toFloat()
            // Scandinavia / north
            blob(c, w, h, floatArrayOf(.30f,.02f,.42f,.00f,.50f,.10f,.46f,.24f,.38f,.30f,.34f,.20f,.28f,.12f), land)
            // Western Europe
            blob(c, w, h, floatArrayOf(.18f,.34f,.30f,.28f,.40f,.34f,.44f,.48f,.36f,.62f,.24f,.66f,.16f,.54f,.14f,.42f), land)
            // Iberia
            blob(c, w, h, floatArrayOf(.12f,.62f,.24f,.60f,.28f,.72f,.18f,.80f,.10f,.74f), land)
            // Eastern Europe / Russia sweep
            blob(c, w, h, floatArrayOf(.48f,.06f,.78f,.02f,.98f,.10f,.96f,.34f,.78f,.46f,.58f,.44f,.48f,.30f), land)
            blob(c, w, h, floatArrayOf(.52f,.48f,.74f,.46f,.86f,.58f,.80f,.76f,.60f,.80f,.50f,.66f), land)
            // Britain
            blob(c, w, h, floatArrayOf(.20f,.18f,.26f,.16f,.27f,.30f,.21f,.34f,.18f,.26f), land)
            // North America hint (left edge) + Japan hint (right edge)
            blob(c, w, h, floatArrayOf(.00f,.10f,.10f,.06f,.13f,.22f,.06f,.36f,.00f,.34f), land)
            blob(c, w, h, floatArrayOf(.90f,.30f,.95f,.26f,.97f,.40f,.92f,.50f,.89f,.40f), land)

            // Selected country highlight
            val (cx, cy, shape) = when {
                country.contains("هلند") -> Triple(.33f, .36f,
                    floatArrayOf(.30f,.32f,.36f,.31f,.37f,.38f,.33f,.42f,.30f,.38f))
                country.contains("آمریکا") -> Triple(.06f, .22f,
                    floatArrayOf(.00f,.12f,.11f,.08f,.13f,.26f,.05f,.38f,.00f,.34f))
                country.contains("ژاپن") -> Triple(.93f, .38f,
                    floatArrayOf(.90f,.28f,.96f,.24f,.98f,.42f,.92f,.54f,.89f,.40f))
                country.contains("سوئد") -> Triple(.38f, .16f,
                    floatArrayOf(.33f,.04f,.42f,.02f,.45f,.18f,.40f,.34f,.35f,.26f,.33f,.14f))
                else -> Triple(.33f, .36f,
                    floatArrayOf(.30f,.32f,.36f,.31f,.37f,.38f,.33f,.42f,.30f,.38f))
            }
            hi.color = if (connected) Color.parseColor("#147A63") else Color.parseColor("#2A4A44")
            blob(c, w, h, shape, hi)
            // Dashed arc from bottom-right (home) to selected country + dot
            val p = Path()
            p.moveTo(w * .98f, h * .98f)
            p.quadTo(w * .78f, h * .30f, w * cx, h * cy)
            c.drawPath(p, arc)
            if (connected) {
                dot.alpha = 70; c.drawCircle(w * cx, h * cy, 26f, dot)
                dot.alpha = 255; c.drawCircle(w * cx, h * cy, 12f, dot)
            } else {
                dot.alpha = 160; c.drawCircle(w * cx, h * cy, 9f, dot); dot.alpha = 255
            }
        }
    }
}
