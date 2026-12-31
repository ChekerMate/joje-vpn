package ir.joje.vpn.core

import android.content.Context
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.BufferedReader
import java.io.StringReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** REAL WireGuard core via the official com.wireguard.android:tunnel library.
 *  Needs VpnService consent first (MainActivity requests it). */
class WireGuardCore : VpnCore {
    override val type = CoreType.WIREGUARD
    override var state: CoreState = CoreState.STOPPED
        private set
    private var backend: Backend? = null
    private var tunnel: Tunnel? = null

    override suspend fun start(context: Context, profile: Profile): String =
        withContext(Dispatchers.IO) {
            try {
                state = CoreState.STARTING
                val config = Config.parse(BufferedReader(StringReader(profile.raw)))
                val be = backend ?: GoBackend(context.applicationContext).also { backend = it }
                val t = object : Tunnel {
                    override fun getName() = "jojevpn"
                    override fun onStateChange(newState: Tunnel.State) {}
                }
                tunnel = t
                be.setState(t, Tunnel.State.UP, config)
                state = CoreState.RUNNING
                "WireGuard وصل شد ✅"
            } catch (e: Exception) {
                state = CoreState.ERROR
                "WireGuard وصل نشد: ${e.message ?: e.javaClass.simpleName}"
            }
        }

    override suspend fun stop(context: Context): String = withContext(Dispatchers.IO) {
        try {
            val be = backend; val t = tunnel
            if (be != null && t != null) be.setState(t, Tunnel.State.DOWN, null)
            state = CoreState.STOPPED
            "WireGuard قطع شد"
        } catch (e: Exception) {
            "قطع کردن خطا داد: ${e.message}"
        }
    }
}
