package com.healthplus.app.data.remote

import android.os.Build
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android 4.4 (API 19) supports TLS 1.2 but leaves it switched off. Servers today require TLS 1.2,
 * so on API < 21 every socket gets TLS 1.1 and 1.2 switched on.
 */
fun OkHttpClient.Builder.enableTls12OnOldAndroid(): OkHttpClient.Builder {
    if (Build.VERSION.SDK_INT >= 21) return this
    val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
    val trustManager = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    val context = SSLContext.getInstance("TLSv1.2").apply { init(null, arrayOf(trustManager), null) }
    sslSocketFactory(Tls12SocketFactory(context.socketFactory), trustManager)
    val spec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_2).build()
    return connectionSpecs(listOf(spec, ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
}

private class Tls12SocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {
    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean) = enable(delegate.createSocket(s, host, port, autoClose))
    override fun createSocket(host: String, port: Int) = enable(delegate.createSocket(host, port))
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int) =
        enable(delegate.createSocket(host, port, localHost, localPort))
    override fun createSocket(host: InetAddress, port: Int) = enable(delegate.createSocket(host, port))
    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int) =
        enable(delegate.createSocket(address, port, localAddress, localPort))

    private fun enable(socket: Socket): Socket {
        if (socket is SSLSocket) socket.enabledProtocols = arrayOf("TLSv1.1", "TLSv1.2")
        return socket
    }
}
