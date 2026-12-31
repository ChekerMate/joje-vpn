package ir.joje.vpn

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
 * UI designed with Google AI Studio (saved prompt) and implemented in Views:
 * Persian RTL, deep-space neon glass, big circular 3-state connect button,
 * 4 pages Home/Configs/Scout/Settings, engine cards.
 * Built-in configs: assets private conf files if present (private build only;
 * public build ships none). Never log config contents.
 */
class MainActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val cores: Map<CoreType, VpnCore> = mapOf(
        CoreType.SING_BOX to SingBoxCore(),
        CoreType.WIREGUARD to WireGuardCore(),
        CoreType.OPENVPN to OpenVpnCore(),
    )
    private var selected: CoreType = CoreType.WIREGUARD
    private var connected = false
    private var connecting = false
    private var startedAt = 0L
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var timer: TextView
    private lateinit var connectBtn: TextView
    private lateinit var input: EditText
    private lateinit var pages: FrameLayout
    private val pageViews = mutableListOf<View>()
    private val navBtns = mutableListOf<TextView>()
    private var pendingProfile: Profile? = null
    private var builtin: List<Pair<String, String>> = emptyList() // name to raw

    companion object {
        val BG = Color.parseColor("#070B14")
        val MID = Color.parseColor("#0F172A")
        val GLASS = Color.parseColor("#141D33")
        val CARD = Color.parseColor("#1B2642")
        val BORDER = Color.parseColor("#2A3958")
        val GOLD = Color.parseColor("#FFB800")
        val CYAN = Color.parseColor("#00E5FF")
        val EMERALD = Color.parseColor("#10B981")
        val AMBER = Color.parseColor("#F59E0B")
        val RED = Color.parseColor("#EF4444")
        val SNOW = Color.parseColor("#F8FAFC")
        val GRAY = Color.parseColor("#94A3B8")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun card(bg: Int = GLASS, radius: Float = 18f, stroke: Int = BORDER): GradientDrawable =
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        builtin = loadBuiltin()
        if (builtin.isNotEmpty()) selected = CoreType.WIREGUARD

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }
        header.addView(tv("🐣 جوجه VPN", 24f, GOLD, true))
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(tv("v0.4.0", 13f, GRAY))
        root.addView(header)

        pages = FrameLayout(this)
        root.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        pageViews += homePage(); pageViews += configsPage(); pageViews += scoutPage(); pageViews += settingsPage()
        pageViews.forEach { pages.addView(it) }

        // Bottom nav
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(MID); setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        listOf("🏠 خانه", "📂 کانفیگ‌ها", "🔭 اسکات", "⚙️ تنظیمات").forEachIndexed { i, label ->
            val b = tv(label, 15f, GRAY, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(6), dp(10), dp(6), dp(10))
                setOnClickListener { showPage(i) }
            }
            navBtns += b; nav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        showPage(0)
        if (builtin.isNotEmpty()) status.text = "${builtin.size} کانفیگ پروتون داخل برنامه آماده‌ست؛ از صفحه کانفیگ‌ها انتخاب کن و وصل شو."
    }

    private fun showPage(i: Int) {
        pageViews.forEachIndexed { idx, v -> v.visibility = if (idx == i) View.VISIBLE else View.GONE }
        navBtns.forEachIndexed { idx, b ->
            b.setTextColor(if (idx == i) GOLD else GRAY)
            b.background = if (idx == i) card(GLASS, 14f) else null
        }
    }

    private fun scroll(col: LinearLayout) = ScrollView(this).apply {
        setBackgroundColor(BG); addView(col)
    }
    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(24))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun homePage(): View {
        val col = column()
        // Status card + circular connect button
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = card(GLASS, 24f); setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        status = tv("آماده‌ام؛ کانفیگ انتخاب کن و وصل شو.", 15f, GRAY).apply { gravity = Gravity.CENTER }
        hero.addView(status); hero.addView(spacer(18))
        connectBtn = tv("اتصال", 22f, Color.BLACK, true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(170), dp(170))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(GOLD); setStroke(dp(4), CYAN)
            }
            setOnClickListener { if (connected || connecting) disconnect() else connect() }
        }
        hero.addView(connectBtn); hero.addView(spacer(14))
        timer = tv("00:00:00", 18f, CYAN, true).apply { gravity = Gravity.CENTER }
        hero.addView(timer)
        hero.addView(tv("سرعت و پینگ بعد از اتصال واقعی نمایش داده می‌شود.", 12f, GRAY).apply { gravity = Gravity.CENTER })
        col.addView(hero); col.addView(spacer(18))

        col.addView(tv("موتور اتصال", 18f, SNOW, true)); col.addView(spacer(10))
        val engines = listOf(
            Triple(CoreType.SING_BOX, "sing-box", "BPB / VLESS / Trojan"),
            Triple(CoreType.WIREGUARD, "WireGuard", "سریع — پروتون آماده"),
            Triple(CoreType.OPENVPN, "OpenVPN", "فایل .ovpn"),
        )
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cards = mutableListOf<TextView>()
        engines.forEach { (core, name, desc) ->
            val c = tv("$name\n$desc", 14f, SNOW, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(8), dp(16), dp(8), dp(16))
                setOnClickListener {
                    selected = core
                    cards.forEach { it.background = card(GLASS, 16f) }
                    background = card(CARD, 16f, GOLD)
                    status.text = "موتور انتخاب شد: $name"
                }
            }
            if (core == selected) c.background = card(CARD, 16f, GOLD) else c.background = card(GLASS, 16f)
            cards += c
            row.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        col.addView(row); col.addView(spacer(12))
        col.addView(tv("WARP و Xray: مرحله‌های بعدی (کاتالوگ در تنظیمات).", 13f, GRAY))
        col.addView(spacer(8))
        col.addView(tv("⚠️ صادقانه: WireGuard و sing-box (بیلد CI) هسته واقعی دارند؛ OpenVPN فعلاً بررسی کانفیگ دارد.", 13f, AMBER))
        return scroll(col)
    }

    private fun configsPage(): View {
        val col = column()
        col.addView(tv("کانفیگ‌های آماده", 18f, SNOW, true)); col.addView(spacer(10))
        if (builtin.isEmpty()) {
            col.addView(tv("کانفیگ آماده‌ای داخل این نسخه نیست؛ پایین کانفیگ خودت را بچسبان.", 14f, GRAY))
        } else builtin.forEach { (name, raw) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = card(GLASS, 16f); setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            item.addView(tv("🛡 $name\nWireGuard — پروتون", 15f, SNOW, true), LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(pill("اتصال", GOLD, Color.BLACK) {
                selected = CoreType.WIREGUARD
                showPage(0); connectWith(Profile(name, CoreType.WIREGUARD, raw))
            })
            col.addView(item); col.addView(spacer(10))
        }
        col.addView(spacer(8))
        col.addView(tv("کانفیگ یا لینک اشتراک خودت", 18f, SNOW, true)); col.addView(spacer(10))
        input = EditText(this).apply {
            hint = "vless://…  یا  [Interface]…  یا  https://…/sub"
            setTextColor(SNOW); setHintTextColor(GRAY); minLines = 4
            gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_LTR
            background = card(MID, 16f); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(input); col.addView(spacer(12))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(pill("بررسی", CARD, CYAN) { check() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(pill("اتصال", GOLD, Color.BLACK) { showPage(0); connect() }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row)
        return scroll(col)
    }

    private fun scoutPage(): View {
        val col = column()
        col.addView(tv("🔭 اسکات", 20f, SNOW, true)); col.addView(spacer(8))
        col.addView(tv("همه کانفیگ‌های آماده و خط‌های صفحه کانفیگ‌ها روی خط خودت تست و رتبه‌بندی می‌شوند.", 14f, GRAY))
        col.addView(spacer(16))
        val out = tv("", 14f, SNOW)
        col.addView(pill("تست همه", CYAN, Color.BLACK) {
            val lines = builtin.map { it.second } +
                input.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) { out.text = "کانفیگی برای تست نیست."; return@pill }
            out.text = "در حال تست ${lines.size} مورد…"
            scope.launch {
                val results = withContext(Dispatchers.IO) {
                    lines.mapNotNull { line ->
                        Scout.hostPortOf(line)?.let { (h, port) -> Scout.test(ConfigParser.nameOf(line), h, port) }
                    }
                }
                out.text = if (results.isEmpty()) "مورد قابل تستی پیدا نشد."
                    else "سریع‌ترین اول:\n" + Scout.rank(results)
            }
        })
        col.addView(spacer(16)); col.addView(out)
        return scroll(col)
    }

    private fun settingsPage(): View {
        val col = column()
        col.addView(tv("⚙️ تنظیمات", 20f, SNOW, true)); col.addView(spacer(12))
        val prefs = getSharedPreferences("joje", MODE_PRIVATE)
        listOf(
            "kill_switch" to "Kill Switch (قطع اینترنت هنگام قطع VPN)",
            "auto_connect" to "اتصال خودکار هنگام باز شدن برنامه",
            "iran_direct" to "مسیریابی هوشمند ایران (.ir مستقیم)",
        ).forEach { (key, label) ->
            val sw = Switch(this).apply {
                text = label; setTextColor(SNOW); textSize = 15f
                isChecked = prefs.getBoolean(key, key == "iran_direct")
                setPadding(dp(16), dp(14), dp(16), dp(14)); background = card(GLASS, 16f)
                setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
            }
            col.addView(sw); col.addView(spacer(10))
        }
        col.addView(tv("این سوییچ‌ها فعلاً ذخیره می‌شوند؛ اعمال کاملشان در هسته مرحله بعد است.", 12f, GRAY))
        col.addView(spacer(16))
        val out = tv("", 13f, GRAY)
        col.addView(pill("کاتالوگ موتورها", CARD, CYAN) { out.text = EngineCatalog.render() })
        col.addView(spacer(12)); col.addView(out); col.addView(spacer(12))
        col.addView(tv("روش‌های اضطراری جدا (از قبل نصب کن): Psiphon، Lantern، Tor+Snowflake، Proton Stealth، Ceno.", 13f, GRAY))
        col.addView(spacer(8))
        col.addView(tv("ایده چندموتوره از MLM VPN (mlmvpn، GPLv3)؛ رابط با Google AI Studio طراحی شد.", 12f, GRAY))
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
        val (label, color) = when (state) {
            "connecting" -> "در حال اتصال…" to AMBER
            "connected" -> "متصل ✅\nقطع" to EMERALD
            else -> "اتصال" to GOLD
        }
        connectBtn.text = label
        connectBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(4), CYAN)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (connected) {
                val s = (System.currentTimeMillis() - startedAt) / 1000
                timer.text = String.format("%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
                handler.postDelayed(this, 1000)
            }
        }
    }

    private fun currentProfile(): Profile? {
        val raw = input.text.toString().trim()
        if (raw.isEmpty()) {
            builtin.firstOrNull()?.let { return Profile(it.first, CoreType.WIREGUARD, it.second) }
            status.text = "اول از صفحه کانفیگ‌ها یکی را انتخاب کن یا کانفیگ بچسبان."; return null
        }
        ConfigParser.detect(raw)?.let { selected = it }
        return Profile(ConfigParser.nameOf(raw), selected, raw)
    }

    private fun check() {
        val raw = input.text.toString().trim()
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            status.text = "در حال گرفتن اشتراک…"; showPage(0)
            scope.launch {
                val body = withContext(Dispatchers.IO) {
                    try { URL(raw).readText() } catch (e: Exception) { "ERR:${e.message}" }
                }
                if (body.startsWith("ERR:")) { status.text = "اشتراک گرفته نشد: ${body.drop(4)}"; return@launch }
                val links = ConfigParser.expandSubscription(body)
                if (links.isEmpty()) { status.text = "در اشتراک کانفیگی پیدا نشد."; return@launch }
                input.setText(links.first())
                status.text = "${links.size} کانفیگ پیدا شد؛ اولی انتخاب شد."
                check()
            }
            return
        }
        val p = currentProfile() ?: return
        showPage(0)
        status.text = when (p.core) {
            CoreType.SING_BOX -> try {
                if (p.raw.startsWith("{")) "JSON sing-box معتبر به نظر می‌رسد ✅"
                else { ConfigParser.singBoxConfig(p.raw); "کانفیگ sing-box ساخته شد ✅" }
            } catch (e: Exception) { "کانفیگ خراب است: ${e.message}" }
            CoreType.WIREGUARD -> "کانفیگ WireGuard شناخته شد ✅ دکمه اتصال را بزن."
            CoreType.OPENVPN -> "فایل OpenVPN شناخته شد ✅ (هسته بومی به‌زودی)"
        }
    }

    private fun connect() { currentProfile()?.let { connectWith(it) } }

    private fun connectWith(p: Profile) {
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
            connecting = false
            connected = cores[p.core]!!.state == CoreState.RUNNING
            if (connected) { startedAt = System.currentTimeMillis(); setState("connected"); handler.post(tick) }
            else setState("idle")
        }
    }

    private fun disconnect() {
        scope.launch {
            status.text = cores[selected]!!.stop(this@MainActivity)
            connected = false; connecting = false; setState("idle"); timer.text = "00:00:00"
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
}
