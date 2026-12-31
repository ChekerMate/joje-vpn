package ir.joje.vpn.core

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * sing-box core (Phase 1A): config generation is real; when libbox.aar is
 * bundled (CI gomobile build) it connects in-app via LibboxBridge +
 * JojeVpnService (prepare -> TUN fd + protect). Without the AAR it says so
 * honestly and the config still works in Karing. Never fakes a tunnel.
 */
class SingBoxCore : VpnCore {
    override val type = CoreType.SING_BOX
    override var state: CoreState = CoreState.STOPPED
        private set

    override suspend fun start(context: Context, profile: Profile): String =
        withContext(Dispatchers.IO) {
            val config = try {
                if (profile.raw.trim().startsWith("{")) profile.raw
                else ConfigParser.singBoxConfig(profile.raw)
            } catch (e: Exception) {
                state = CoreState.ERROR
                return@withContext "کانفیگ sing-box خراب است: ${e.message}"
            }
            if (!LibboxBridge.isBundled()) {
                state = CoreState.NOT_BUNDLED
                return@withContext "کانفیگ sing-box ساخته و بررسی شد ✅ ولی هسته بومی libbox در این APK نیست " +
                    "(بیلد CI با gomobile اضافه‌اش می‌کند)؛ فعلاً همین کانفیگ در Karing کار می‌کند."
            }
            state = CoreState.STARTING
            JojeVpnService.lastStatus = ""
            context.startService(Intent(context, JojeVpnService::class.java).apply {
                action = JojeVpnService.ACTION_START_SINGBOX
                putExtra(JojeVpnService.EXTRA_CONFIG, config)
            })
            // Wait briefly for the service thread to report.
            repeat(50) {
                if (JojeVpnService.lastStatus.isNotEmpty()) {
                    val s = JojeVpnService.lastStatus
                    state = if (s.contains("✅")) CoreState.RUNNING else CoreState.ERROR
                    return@withContext s
                }
                delay(200)
            }
            state = CoreState.STARTING
            "sing-box در حال اتصال است… (اگر وصل نشد، لاگ/کانفیگ را بررسی کن)"
        }

    override suspend fun stop(context: Context): String {
        context.startService(Intent(context, JojeVpnService::class.java).apply {
            action = JojeVpnService.ACTION_STOP
        })
        state = CoreState.STOPPED
        return "sing-box قطع شد"
    }
}

/**
 * OpenVPN core (Phase 1B): deep .ovpn validation is real; native core
 * (openvpn3 MPL-2.0 / ics-openvpn GPLv2, as in MLM) is detected via
 * OpenVpnBridge when its AAR is vendored by CI. Never fakes a tunnel.
 */
class OpenVpnCore : VpnCore {
    override val type = CoreType.OPENVPN
    override var state: CoreState = CoreState.STOPPED
        private set

    override suspend fun start(context: Context, profile: Profile): String {
        val v = OpenVpnBridge.validate(profile.raw)
        if (!v.ok) {
            state = CoreState.ERROR
            return "فایل .ovpn مشکل دارد: ${v.problems.joinToString("، ")}"
        }
        val entry = OpenVpnBridge.bundledEntryPoint()
        return if (entry == null) {
            state = CoreState.NOT_BUNDLED
            "پروفایل OpenVPN معتبر است ✅ (${v.summary}) ولی هسته بومی OpenVPN در این APK نیست؛ " +
                "بیلد CI اضافه‌اش می‌کند. (CORES.md)"
        } else {
            state = CoreState.ERROR
            "هسته OpenVPN پیدا شد ($entry) ولی سیم‌کشی سرویسش قدم بعدی است؛ اتصال جعلی نمی‌سازم."
        }
    }

    override suspend fun stop(context: Context): String = "OpenVPN در حال اجرا نیست"
}
