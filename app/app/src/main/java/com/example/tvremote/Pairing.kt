package com.example.tvremote

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

object Pb {
    fun varint(value: Int): ByteArray {
        val o = ByteArrayOutputStream()
        var v = value
        while ((v and 0x7F.inv()) != 0) {
            o.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        o.write(v)
        return o.toByteArray()
    }

    fun int(num: Int, v: Int): ByteArray = varint(num shl 3) + varint(v)
    fun bytes(num: Int, b: ByteArray): ByteArray =
        varint((num shl 3) or 2) + varint(b.size) + b
    fun str(num: Int, s: String): ByteArray = bytes(num, s.toByteArray())

    fun readVarint(inp: InputStream): Int {
        var shift = 0
        var result = 0
        while (true) {
            val b = inp.read()
            if (b < 0) throw IOException("Соединение закрыто телевизором")
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
    }

    fun parse(data: ByteArray): Map<Int, Any> {
        val m = HashMap<Int, Any>()
        var i = 0
        fun varintAt(): Long {
            var shift = 0
            var r = 0L
            while (i < data.size) {
                val b = data[i++].toInt() and 0xFF
                r = r or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return r
        }
        while (i < data.size) {
            val tag = varintAt().toInt()
            val num = tag ushr 3
            when (tag and 7) {
                0 -> m[num] = varintAt()
                2 -> {
                    val len = varintAt().toInt()
                    if (i + len > data.size) return m
                    m[num] = data.copyOfRange(i, i + len)
                    i += len
                }
                1 -> i += 8
                5 -> i += 4
                else -> return m
            }
        }
        return m
    }
}

class Identity(val key: PrivateKey, val cert: X509Certificate) {
    companion object {
        fun loadOrCreate(dir: File): Identity {
            val kf = File(dir, "client_key.der")
            val cf = File(dir, "client_cert.der")
            if (kf.exists() && cf.exists()) {
                try {
                    val key = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
                    val cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(ByteArrayInputStream(cf.readBytes())) as X509Certificate
                    return Identity(key, cert)
                } catch (e: Exception) {
                }
            }
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048)
            val kp = kpg.generateKeyPair()
            val name = X500Name("CN=atvremote")
            val now = System.currentTimeMillis()
            val builder = JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now),
                Date(now - 86400000L), Date(now + 20L * 365L * 86400000L),
                name, kp.public
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
            val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
            kf.writeBytes(kp.private.encoded)
            cf.writeBytes(cert.encoded)
            return Identity(kp.private, cert)
        }
    }
}

class FixedKeyManager(
    private val key: PrivateKey,
    private val chain: Array<X509Certificate>
) : X509KeyManager {
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? =
        arrayOf("client")

    override fun chooseClientAlias(
        keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?
    ): String? = "client"

    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
    override fun chooseServerAlias(
        keyType: String?, issuers: Array<out Principal>?, socket: Socket?
    ): String? = null

    override fun getCertificateChain(alias: String?): Array<X509Certificate> = chain
    override fun getPrivateKey(alias: String?): PrivateKey = key
}

class TrustAll : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf<X509Certificate>()
}

private fun BigInteger.unsignedBytes(): ByteArray {
    val b = toByteArray()
    return if (b.size > 1 && b[0] == 0.toByte()) b.copyOfRange(1, b.size) else b
}

class PairingSession(private val identity: Identity, private val host: String) {
    private var socket: SSLSocket? = null
    private lateinit var inp: DataInputStream
    private lateinit var out: OutputStream
    private var serverCert: X509Certificate? = null

    fun start() {
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(
            arrayOf<KeyManager>(FixedKeyManager(identity.key, arrayOf(identity.cert))),
            arrayOf<TrustManager>(TrustAll()),
            null
        )
        val s = ctx.socketFactory.createSocket() as SSLSocket
        socket = s
        s.connect(InetSocketAddress(host, 6467), 8000)
        s.soTimeout = 60000
        s.startHandshake()
        serverCert = s.session.peerCertificates[0] as X509Certificate
        inp = DataInputStream(s.inputStream)
        out = s.outputStream

        send(Pb.bytes(10, Pb.str(1, "androidtvremote2") + Pb.str(2, "TV Remote")))
        read()
        send(Pb.bytes(20, Pb.bytes(1, Pb.int(1, 3) + Pb.int(2, 6)) + Pb.int(3, 1)))
        read()
        send(Pb.bytes(30, Pb.bytes(1, Pb.int(1, 3) + Pb.int(2, 6)) + Pb.int(2, 1)))
        read()
    }

    fun finish(code: String) {
        val c = code.trim().uppercase()
        if (c.length != 6 || !c.all { it in "0123456789ABCDEF" }) {
            throw IOException("Код: 6 символов, цифры 0-9 и буквы A-F")
        }
        val nonce = ByteArray(2) { i -> c.substring(2 + i * 2, 4 + i * 2).toInt(16).toByte() }
        val cp = identity.cert.publicKey as RSAPublicKey
        val sp = serverCert!!.publicKey as RSAPublicKey
        val md = MessageDigest.getInstance("SHA-256")
        md.update(cp.modulus.unsignedBytes())
        md.update(cp.publicExponent.unsignedBytes())
        md.update(sp.modulus.unsignedBytes())
        md.update(sp.publicExponent.unsignedBytes())
        md.update(nonce)
        val digest = md.digest()
        if ((digest[0].toInt() and 0xFF) != c.substring(0, 2).toInt(16)) {
            throw IOException("Неверный код, проверьте и введите ещё раз")
        }
        send(Pb.bytes(40, Pb.bytes(1, digest)))
        read()
    }

    fun close() {
        try {
            socket?.close()
        } catch (e: Exception) {
        }
    }

    private fun send(payload: ByteArray) {
        val body = Pb.int(1, 2) + Pb.int(2, 200) + payload
        out.write(Pb.varint(body.size) + body)
        out.flush()
    }

    private fun read(): Map<Int, Any> {
        val len = Pb.readVarint(inp)
        val data = ByteArray(len)
        inp.readFully(data)
        val m = Pb.parse(data)
        val status = m[2] as? Long
        if (status != null && status != 200L) {
            throw IOException("Телевизор отклонил запрос (статус $status)")
        }
        return m
    }
}
