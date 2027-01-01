package com.aroet.ikroguard.data.vpn

import com.aroet.ikroguard.data.repository.BlocklistUpdater
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.aroet.ikroguard.data.model.ProtectionStatus
import com.aroet.ikroguard.data.repository.SettingsRepository
import com.aroet.ikroguard.data.repository.StatsRepository
import com.aroet.ikroguard.util.NotificationHelper
import com.aroet.ikroguard.util.VpnUtils
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Local DNS filter built on top of [VpnService].
 * Only packets addressed to the VPN's synthetic DNS endpoints are routed into the tunnel.
 * Allowed DNS questions are forwarded to the selected resolver; page contents are not proxied.
 */
class LocalVpnService : VpnService(), StatsRepository.Listener {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var vpnInterface: ParcelFileDescriptor? = null
    private var filterEngine: DomainFilterEngine? = null
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var statsRepo: StatsRepository

    @Volatile
    private var isRunning = false
    private var readerThread: Thread? = null
    private var workerExecutor: ExecutorService? = null

    @Volatile
    private var upstreamDnsServers: List<String> = listOf("1.1.1.1", "8.8.8.8", "9.9.9.9")

    private var receiverRegistered = false
    private var privateDnsObserverRegistered = false

    private val privateDnsObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            if (isRunning && VpnUtils.isPrivateDnsStrict(this@LocalVpnService)) {
                NotificationHelper.showPrivateDnsConflictNotification(this@LocalVpnService)
                stopProtection(userInitiated = false)
            }
        }
    }

    private val listUpdate = object : Runnable {
        override fun run() {
            Thread({
                val adultUpdated = BlocklistUpdater.updateIfDue(applicationContext)
                val adsUpdated = BlocklistUpdater.updateAdsIfDue(applicationContext)
                if (adultUpdated || adsUpdated) filterEngine?.reload()
            }, "ikroguard-update").start()
            // Retry the due-check every six hours. The repository updater itself only downloads
            // again after a successful file is at least 24 hours old.
            mainHandler.postDelayed(this, LIST_UPDATE_RETRY_MS)
        }
    }
    private var statsListenerRegistered = false
    private var lastNotificationUpdate = 0L

    private val reloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == DomainFilterEngine.ACTION_RELOAD_RULES) {
                Thread({ filterEngine?.reload() }, "ikroguard-reload").start()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(this)
        statsRepo = StatsRepository.get(this)
        filterEngine = DomainFilterEngine(this)

        val filter = IntentFilter(DomainFilterEngine.ACTION_RELOAD_RULES)
        ContextCompat.registerReceiver(this, reloadReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true

        try {
            contentResolver.registerContentObserver(
                Settings.Global.getUriFor("private_dns_mode"),
                false,
                privateDnsObserver
            )
            privateDnsObserverRegistered = true
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A service started with startForegroundService() MUST call startForeground() quickly,
        // whatever the action is - otherwise Android kills the app with an exception.
        startForegroundSafely()

        when (intent?.action) {
            ACTION_STOP -> {
                stopProtection(userInitiated = true)
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                stopTunnel()
                startTunnel()
                return START_STICKY
            }
            else -> {
                // null intent = the system restarted us after killing the process
                if (intent == null && !settingsRepo.isProtectionEnabled) {
                    stopProtection(userInitiated = false)
                    return START_NOT_STICKY
                }
                if (!isRunning) startTunnel()
                return START_STICKY
            }
        }
    }

    private fun startForegroundSafely() {
        try {
            val notification = NotificationHelper.buildProtectionNotification(
                this, statsRepo.snapshot().todayBlocked
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NotificationHelper.NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Tunnel lifecycle
    // ---------------------------------------------------------------------------------------

    private fun startTunnel() {
        if (VpnUtils.isPrivateDnsStrict(this)) {
            // Android's DnsManager drops Private DNS server IPs when a VPN lacks a default route,
            // leaving netd with strict TLS mode and an empty server list (breaking all DNS).
            NotificationHelper.showPrivateDnsConflictNotification(this)
            stopProtection(userInitiated = false)
            return
        }
        NotificationHelper.cancelPrivateDnsConflictNotification(this)
        ProtectionState.update(ProtectionStatus.CONNECTING)
        try {
            upstreamDnsServers = settingsRepo.dnsProvider.upstreamChain()

            val builder = Builder()
                .setSession("IkroGuard Protection")
                .setMtu(1500)
                // Local TUN interface addresses MUST differ from the synthetic DNS server IPs.
                // Sharing an IP causes Linux's local routing table (priority 0) to route DNS
                // lookups to loopback instead of tun0, failing immediately with ECONNREFUSED.
                .addAddress("10.200.1.1", 32)
                .addAddress("fd00::1", 128)
                .addDnsServer("10.200.1.2")
                .addDnsServer("fd00::2")
                .addRoute("10.200.1.2", 32)
                .addRoute("fd00::2", 128)

            // Route only the virtual DNS endpoint into the tunnel. Routing public resolver IPs
            // (/32 and /128) also captures HTTPS and other non-DNS traffic to those IPs; this
            // DNS-only tunnel cannot proxy arbitrary TCP/UDP, so doing that would silently break
            // legitimate connections. System DNS is pointed at 10.200.1.2 / fd00::2 and forwarded below.

            // Exclude only IkroGuard itself. DNS upstream sockets are separately protected with
            // VpnService.protect(), so Google Play and Download Manager do not need bypass rules.
            // Keeping system apps inside the VPN improves coverage for their system DNS lookups.
            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {
                // The current app package should always exist; keep startup resilient regardless.
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            val pfd = builder.establish()
            if (pfd == null) {
                // VPN permission is missing or was revoked
                failToStart()
                return
            }

            vpnInterface = pfd
            isRunning = true
            settingsRepo.isProtectionEnabled = true
            ProtectionState.update(ProtectionStatus.PROTECTED)

            if (!statsListenerRegistered) {
                statsRepo.addListener(this)
                statsListenerRegistered = true
            }
            startWorkerLoop(pfd)
            mainHandler.removeCallbacks(listUpdate)
            mainHandler.post(listUpdate)
        } catch (e: Exception) {
            e.printStackTrace()
            failToStart()
        }
    }

    private fun failToStart() {
        settingsRepo.isProtectionEnabled = false
        stopTunnel()
        ProtectionState.update(ProtectionStatus.ERROR)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopTunnel() {
        isRunning = false
        mainHandler.removeCallbacks(listUpdate)

        if (statsListenerRegistered) {
            statsRepo.removeListener(this)
            statsListenerRegistered = false
        }

        try {
            readerThread?.interrupt()
            workerExecutor?.shutdownNow()
            // Closing the descriptor also unblocks the reader thread
            vpnInterface?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            readerThread = null
            workerExecutor = null
            vpnInterface = null
        }
        statsRepo.flush()
    }

    private fun stopProtection(userInitiated: Boolean) {
        if (userInitiated) settingsRepo.isProtectionEnabled = false
        stopTunnel()
        ProtectionState.update(ProtectionStatus.DISCONNECTED)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        // Another VPN took over or the user removed the permission in system settings.
        settingsRepo.isProtectionEnabled = false
        stopTunnel()
        ProtectionState.update(ProtectionStatus.DISCONNECTED)
        NotificationHelper.showRevokedNotification(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        ProtectionState.update(ProtectionStatus.DISCONNECTED)
        if (receiverRegistered) {
            try {
                unregisterReceiver(reloadReceiver)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            receiverRegistered = false
        }
        if (privateDnsObserverRegistered) {
            try {
                contentResolver.unregisterContentObserver(privateDnsObserver)
            } catch (_: Exception) {
            }
            privateDnsObserverRegistered = false
        }
        super.onDestroy()
    }

    /** Keeps the foreground notification's counter fresh without spamming the system. */
    override fun onStatsChanged() {
        val now = SystemClock.elapsedRealtime()
        if (isRunning && now - lastNotificationUpdate > NOTIFICATION_REFRESH_MS) {
            lastNotificationUpdate = now
            NotificationHelper.updateProtectionNotification(this, statsRepo.snapshot().todayBlocked)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Packet loop & Socket management
    // ---------------------------------------------------------------------------------------

    private fun startWorkerLoop(pfd: ParcelFileDescriptor) {
        val executor = ThreadPoolExecutor(
            4, 16, 60L, TimeUnit.SECONDS,
            ArrayBlockingQueue<Runnable>(256),
            ThreadPoolExecutor.DiscardOldestPolicy()
        )
        workerExecutor = executor

        readerThread = Thread({
            val inputStream = FileInputStream(pfd.fileDescriptor)
            val outputStream = FileOutputStream(pfd.fileDescriptor)
            val buffer = ByteArray(32767)
            var consecutiveErrors = 0
            filterEngine?.reload() // big lists: load off the main thread

            while (isRunning && !Thread.currentThread().isInterrupted) {
                try {
                    val length = inputStream.read(buffer)
                    if (length < 0) break
                    if (length == 0) {
                        Thread.sleep(10)
                        continue
                    }
                    consecutiveErrors = 0

                    val packetData = buffer.copyOf(length)
                    val query = DnsPacketParser.parseUdpDnsQuery(packetData, length)
                    if (query != null) {
                        executor.execute { handleQuery(query, outputStream) }
                    } else {
                        val tcpRst = DnsPacketParser.createTcpRstForSyn(packetData, length)
                        if (tcpRst != null) {
                            executor.execute {
                                try {
                                    writePacket(outputStream, tcpRst)
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                } catch (e: InterruptedException) {
                    break
                } catch (e: Exception) {
                    if (!isRunning) break
                    consecutiveErrors++
                    if (consecutiveErrors > 20) {
                        mainHandler.post { if (isRunning) failToStart() }
                        break
                    }
                    try {
                        Thread.sleep(20)
                    } catch (ie: InterruptedException) {
                        break
                    }
                }
            }
        }, "ikroguard-dns-reader").apply { start() }
    }

    private fun handleQuery(query: DnsPacketParser.ParsedDnsQuery, out: FileOutputStream) {
        try {
            val result = filterEngine?.evaluateDomain(query.qName, query.qType)
                ?: DomainFilterEngine.FilterResult.Allowed

            when (result) {
                is DomainFilterEngine.FilterResult.BlockedAdult,
                is DomainFilterEngine.FilterResult.BlockedAd,
                is DomainFilterEngine.FilterResult.BlockedCustom ->
                    writePacket(out, DnsPacketParser.createSinkholeDnsResponse(query))

                is DomainFilterEngine.FilterResult.SafeSearchRedirect ->
                    writePacket(out, DnsPacketParser.createSafeSearchDnsResponse(query, result.targetIp))

                is DomainFilterEngine.FilterResult.Allowed ->
                    forwardDnsToUpstream(query, out)
            }
        } catch (e: Exception) {
            try {
                writePacket(out, DnsPacketParser.createServfailDnsResponse(query))
            } catch (_: Exception) {
                // Tunnel may already be closed.
            }
        }
    }

    private fun writePacket(out: FileOutputStream, packet: ByteArray) {
        synchronized(out) {
            out.write(packet)
            out.flush()
        }
    }

    private fun forwardDnsToUpstream(query: DnsPacketParser.ParsedDnsQuery, out: FileOutputStream) {
        val dnsStart = query.udpOffset + 8
        val dnsLen = ((query.rawBuffer[query.udpOffset + 4].toInt() and 0xFF) shl 8) or
            (query.rawBuffer[query.udpOffset + 5].toInt() and 0xFF)
        val dnsPayloadLen = dnsLen - 8
        if (dnsPayloadLen < 12 || dnsStart + dnsPayloadLen > query.packetLength) {
            try {
                writePacket(out, DnsPacketParser.createServfailDnsResponse(query))
            } catch (_: Exception) {}
            return
        }

        val socket = try {
            DatagramSocket().also {
                if (!protect(it)) {
                    it.close()
                    throw IllegalStateException("protect(socket) failed")
                }
            }
        } catch (_: Exception) {
            if (isRunning) {
                try {
                    writePacket(out, DnsPacketParser.createServfailDnsResponse(query))
                } catch (_: Exception) {}
            }
            return
        }

        socket.use { protectedSocket ->
            try {
                val receiveBuffer = ByteArray(4096)
                val receivePacket = DatagramPacket(receiveBuffer, receiveBuffer.size)

                var success = false
                for (targetIp in upstreamDnsServers) {
                    if (!isRunning) return
                    try {
                        val targetAddr = InetAddress.getByName(targetIp)
                        protectedSocket.send(
                            DatagramPacket(query.rawBuffer, dnsStart, dnsPayloadLen, targetAddr, 53)
                        )
                        val deadline = SystemClock.elapsedRealtime() + UPSTREAM_TIMEOUT_MS
                        while (isRunning) {
                            val remainingMs = (deadline - SystemClock.elapsedRealtime()).toInt()
                            if (remainingMs <= 0) break
                            protectedSocket.soTimeout = remainingMs
                            receivePacket.length = receiveBuffer.size
                            protectedSocket.receive(receivePacket)

                            val len = receivePacket.length
                            val fromExpectedResolver =
                                receivePacket.address.address.contentEquals(targetAddr.address)
                            if (fromExpectedResolver && receivePacket.port == 53 &&
                                DnsPacketParser.isMatchingDnsResponse(query, receiveBuffer, len)
                            ) {
                                writePacket(
                                    out,
                                    DnsPacketParser.createForwardedDnsResponse(query, receiveBuffer, 0, len)
                                )
                                success = true
                                break
                            }
                        }
                        if (success) break
                    } catch (_: Exception) {
                        // Timeout or network error - try next resolver
                    }
                }

                if (!success && isRunning) {
                    writePacket(out, DnsPacketParser.createServfailDnsResponse(query))
                }
            } catch (_: Exception) {
                if (isRunning) {
                    try {
                        writePacket(out, DnsPacketParser.createServfailDnsResponse(query))
                    } catch (_: Exception) {}
                }
            }
        }
    }

    companion object {
        const val ACTION_START = "com.aroet.ikroguard.ACTION_START"
        const val ACTION_STOP = "com.aroet.ikroguard.ACTION_STOP"
        const val ACTION_RESTART = "com.aroet.ikroguard.ACTION_RESTART"

        private const val UPSTREAM_TIMEOUT_MS = 1200
        private const val NOTIFICATION_REFRESH_MS = 15_000L
        private const val LIST_UPDATE_RETRY_MS = 6 * 60 * 60 * 1000L

        /** Starts (or restarts) protection. Caller must already hold VPN consent. */
        fun start(context: Context) {
            sendCommand(context, ACTION_START)
        }

        fun stop(context: Context) {
            // plain startService is enough: the service is already running in the foreground
            context.startService(Intent(context, LocalVpnService::class.java).apply { action = ACTION_STOP })
        }

        /** Re-creates the tunnel so changes such as a new DNS provider take effect. */
        fun restart(context: Context) {
            if (ProtectionState.status == ProtectionStatus.DISCONNECTED) return
            sendCommand(context, ACTION_RESTART)
        }

        /** Tells a running service to re-read custom rules. No-op when protection is off. */
        fun reloadRules(context: Context) {
            context.sendBroadcast(Intent(DomainFilterEngine.ACTION_RELOAD_RULES).apply {
                setPackage(context.packageName)
            })
        }

        private fun sendCommand(context: Context, action: String) {
            val intent = Intent(context, LocalVpnService::class.java).apply { this.action = action }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
