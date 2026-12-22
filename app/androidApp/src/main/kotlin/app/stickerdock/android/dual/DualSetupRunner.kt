package app.stickerdock.android.dual

import android.content.Context
import android.os.Build
import app.stickerdock.android.AppGraph
import app.stickerdock.core.DualSetup
import app.stickerdock.host.DualSetupState
import app.stickerdock.host.DualSetupStep
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * The on-phone Dual Messenger setup (TODO 14). StickerDock pairs with the phone's own Wireless debugging the way a
 * computer would, then runs the three [DualSetup.commands] lines itself.
 *
 * What it can and can't do, by design:
 * - It runs only [DualSetup.commands], built from our own package name and the clone's numeric user id. Nothing typed
 *   reaches the shell; the pairing code goes to the pairing handshake only and is never stored or logged.
 * - The pairing key lives in memory for this one setup and is never written anywhere, so nothing can reuse the
 *   pairing later. Android lists it under "Paired devices" as "StickerDock setup"; forgetting it there is harmless.
 * - It talks to 127.0.0.1 only. mDNS is used just to learn the two port numbers Wireless debugging picks.
 *
 * [DualSetupService] keeps the process alive while the person is in Settings and carries the code-entry notification.
 */
object DualSetupRunner {
    private val _state = MutableStateFlow(DualSetupState())
    val state: StateFlow<DualSetupState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pairingScan: AdbMdns? = null
    @Volatile private var pairingPort = -1
    @Volatile private var cloneUser = 0
    private var job: Job? = null

    private const val LOOPBACK = "127.0.0.1"

    /** Starts listening for the "Pair device with pairing code" screen, which advertises its port while it is open. */
    @Synchronized
    fun listen(context: Context, cloneUserId: Int) {
        if (job?.isActive == true) return
        stopListening()
        cloneUser = cloneUserId
        pairingPort = -1
        _state.value = DualSetupState(DualSetupStep.WAITING_FOR_CODE_SCREEN)
        pairingScan = AdbMdns(context.applicationContext, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { _, port ->
            pairingPort = port
            val step = _state.value.step
            if (step == DualSetupStep.WAITING_FOR_CODE_SCREEN || step == DualSetupStep.READY_FOR_CODE) {
                _state.value = DualSetupState(if (port > 0) DualSetupStep.READY_FOR_CODE else DualSetupStep.WAITING_FOR_CODE_SCREEN)
            }
        }.also { it.start() }
        record(context, "listening for the pairing screen")
    }

    /** Pairs with [input] (checked to be 6 digits) and, if that works, runs the setup. */
    @Synchronized
    fun submit(context: Context, input: String?) {
        if (job?.isActive == true) return
        val step = _state.value.step
        if (step != DualSetupStep.WAITING_FOR_CODE_SCREEN && step != DualSetupStep.READY_FOR_CODE) return
        val code = DualSetup.pairingCode(input.orEmpty())
            ?: return run { _state.value = _state.value.copy(message = "Type the 6 digits shown under “Pair device with pairing code”.") }
        val port = pairingPort
        if (port <= 0) {
            _state.value = DualSetupState(DualSetupStep.WAITING_FOR_CODE_SCREEN,
                "Open “Pair device with pairing code” in Wireless debugging first, then type the code it shows.")
            return
        }
        val app = context.applicationContext
        job = scope.launch { pairAndRun(app, port, code) }
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
        stopListening()
        _state.value = DualSetupState()
    }

    /** Called when the service's time is up and nothing finished. */
    @Synchronized
    fun timeUp() {
        if (_state.value.step == DualSetupStep.DONE) return
        job?.cancel()
        stopListening()
        _state.value = DualSetupState(DualSetupStep.FAILED, "Setup took too long and stopped. Start it again when Wireless debugging is on.")
    }

    @Synchronized
    private fun stopListening() {
        runCatching { pairingScan?.stop() }
        pairingScan = null
    }

    private suspend fun pairAndRun(app: Context, pairingPort: Int, code: String) {
        val connection = SetupConnection()
        try {
            _state.value = DualSetupState(DualSetupStep.PAIRING)
            val paired = try {
                stage(20) { connection.pair(LOOPBACK, pairingPort, code) }
            } catch (e: Exception) {
                if (e is TimeoutCancellationException) throw e
                false
            }
            if (!paired) return fail(app, "pair", "That code didn't work. Codes change each time the pairing screen opens: " +
                "open “Pair device with pairing code” again and type the new one.")
            stopListening()

            _state.value = DualSetupState(DualSetupStep.CONNECTING)
            val connectPort = findConnectPort(app)
                ?: return fail(app, "connect", "Paired, but Wireless debugging stopped answering. Check it is still on, then try again.")
            if (!stage(20) { connection.connect(LOOPBACK, connectPort) }) {
                return fail(app, "connect", "Paired, but Wireless debugging didn't let StickerDock in. Try again.")
            }

            _state.value = DualSetupState(DualSetupStep.RUNNING)
            for (command in DualSetup.commands(app.packageName, cloneUser)) {
                val result = DualSetup.parse(stage(30) { shell(connection, DualSetup.withExitStatus(command)) })
                if (!result.ok) return fail(app, "run", "A setup step didn't work: ${result.reason ?: "no reason given"}.")
            }
            _state.value = DualSetupState(DualSetupStep.DONE,
                "Your second WhatsApp is set up. You can turn Wireless debugging off now.")
            record(app, "done")
        } catch (e: TimeoutCancellationException) {
            fail(app, "timeout", "Wireless debugging took too long to answer. Check it is on and the phone is on Wi‑Fi, then try again.")
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            fail(app, e.javaClass.simpleName, "Setup stopped: ${e.message ?: e.javaClass.simpleName}. Try again.")
        } finally {
            runCatching { connection.close() }
            stopListening()
        }
    }

    private fun fail(app: Context, where: String, message: String) {
        _state.value = DualSetupState(DualSetupStep.FAILED, message)
        record(app, "failed at $where")
    }

    // The event log notes steps only: never the code, the ports or command output.
    private fun record(context: Context, what: String) = runCatching { AppGraph.get(context).events.record("dual-setup", what) }

    private suspend fun <T> stage(seconds: Long, block: () -> T): T =
        withTimeout(TimeUnit.SECONDS.toMillis(seconds)) { runInterruptible(Dispatchers.IO) { block() } }

    /** Wireless debugging's connect port, which it advertises over mDNS once it is on. */
    private suspend fun findConnectPort(app: Context): Int? {
        val found = CompletableDeferred<Int>()
        val scan = AdbMdns(app, AdbMdns.SERVICE_TYPE_TLS_CONNECT) { _, port -> if (port > 0) found.complete(port) }
        return try {
            scan.start()
            runCatching { withTimeout(15_000) { found.await() } }.getOrNull()
        } finally {
            runCatching { scan.stop() }
        }
    }

    /** Runs one line on the plain shell channel and returns everything it printed once it closes. */
    private fun shell(connection: SetupConnection, line: String): String =
        connection.openStream("shell:$line").use { stream ->
            stream.openInputStream().bufferedReader().readText()
        }

    /** An ADB client whose key exists only for this setup. */
    private class SetupConnection : AbsAdbConnectionManager() {
        private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
        private val certificate = selfSigned(key)

        init {
            setApi(Build.VERSION.SDK_INT)
            setTimeout(20, TimeUnit.SECONDS)
        }

        override fun getPrivateKey(): PrivateKey = key.private
        override fun getCertificate(): Certificate = certificate
        override fun getDeviceName(): String = "StickerDock setup"
    }

    /** A plain self-signed certificate for the TLS that pairing and connecting use. Built from Bouncy Castle's ASN.1 types. */
    private fun selfSigned(key: java.security.KeyPair): Certificate {
        val name = X500Name("CN=StickerDock setup")
        val algorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
        val now = System.currentTimeMillis()
        val tbs = V3TBSCertificateGenerator().apply {
            setSerialNumber(ASN1Integer(BigInteger(63, SecureRandom()).add(BigInteger.ONE)))
            setIssuer(name)
            setSubject(name)
            setStartDate(Time(Date(now - TimeUnit.DAYS.toMillis(1))))
            setEndDate(Time(Date(now + TimeUnit.DAYS.toMillis(30))))
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(key.public.encoded))
            setSignature(algorithm)
        }.generateTBSCertificate()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(tbs.getEncoded(ASN1Encoding.DER))
            sign()
        }
        val der = DERSequence(ASN1EncodableVector().apply { add(tbs); add(algorithm); add(DERBitString(signature)) })
            .getEncoded(ASN1Encoding.DER)
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
    }
}
