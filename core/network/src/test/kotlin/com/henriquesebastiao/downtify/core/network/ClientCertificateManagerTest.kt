package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.session.ClientCertificateManager
import com.henriquesebastiao.downtify.core.network.session.ClientCredentials
import com.henriquesebastiao.downtify.core.network.session.ClientKeyLoader
import java.security.KeyPairGenerator
import javax.net.ssl.SSLContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientCertificateManagerTest {

    @Test
    fun unpairedCertificateRequiresExplicitHostApproval() {
        val manager = ClientCertificateManager(
            aliasProvider = { "selected-cert" },
            baseUrlProvider = { null },
            loader = ClientKeyLoader { null },
        )
        val context = SSLContext.getDefault()
        val chosen = context.createSSLEngine("music.example.com", 443)
        val other = context.createSSLEngine("other.example.com", 443)
        assertNull(manager.chooseEngineClientAlias(null, null, chosen))
        manager.allowPairingHost("https://music.example.com")
        assertEquals("selected-cert", manager.chooseEngineClientAlias(null, null, chosen))
        assertNull(manager.chooseEngineClientAlias(null, null, other))
        manager.allowPairingHost(null)
        assertNull(manager.chooseEngineClientAlias(null, null, chosen))
        manager.allowPairingHost("http://music.example.com")
        assertNull(manager.chooseEngineClientAlias(null, null, chosen))
    }

    @Test
    fun pairedAndExplicitlyApprovedHostsAreAllowed() {
        val manager = ClientCertificateManager(
            aliasProvider = { "selected-cert" },
            baseUrlProvider = { "https://paired.example.com" },
            loader = ClientKeyLoader { null },
        )
        manager.allowPairingHost("https://other.example.com")
        val context = SSLContext.getDefault()
        assertEquals(
            "selected-cert",
            manager.chooseEngineClientAlias(null, null, context.createSSLEngine("paired.example.com", 443)),
        )
        assertEquals(
            "selected-cert",
            manager.chooseEngineClientAlias(null, null, context.createSSLEngine("other.example.com", 443)),
        )
        assertNull(manager.chooseEngineClientAlias(null, null, context.createSSLEngine("foreign.example.com", 443)))
    }

    @Test
    fun `presents the certificate only to a paired or approved host`() {
        assertFalse(ClientCertificateManager.allowsHost(null, pairedBaseUrl = null))
        assertFalse(ClientCertificateManager.allowsHost("", pairedBaseUrl = null))
        assertFalse(ClientCertificateManager.allowsHost("music.example.com", pairedBaseUrl = null))
        assertFalse(ClientCertificateManager.allowsHost(null, pairedBaseUrl = "https://music.example.com"))
        assertFalse(ClientCertificateManager.allowsHost("", pairedBaseUrl = "https://music.example.com"))
        assertTrue(
            ClientCertificateManager.allowsHost(
                peerHost = "music.example.com",
                pairedBaseUrl = "https://music.example.com/downtify",
            ),
        )
        assertTrue(
            ClientCertificateManager.allowsHost(
                peerHost = "MUSIC.EXAMPLE.COM",
                pairedBaseUrl = "https://music.example.com:8443",
            ),
        )
        assertTrue(
            ClientCertificateManager.allowsHost(
                peerHost = "music.example.com:443",
                pairedBaseUrl = "https://music.example.com",
            ),
        )
        assertFalse(
            ClientCertificateManager.allowsHost(
                peerHost = "cdn.thirdparty.example",
                pairedBaseUrl = "https://music.example.com",
            ),
        )
    }

    @Test
    fun `loads and caches the selected alias until cleared`() {
        val generatedKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair().private
        var alias: String? = "cloudflare-mtls"
        val baseUrl = "https://music.example.com"
        var keyLoads = 0

        val loader = ClientKeyLoader {
            keyLoads++
            ClientCredentials(generatedKey, emptyArray())
        }

        val manager = ClientCertificateManager(
            aliasProvider = { alias },
            baseUrlProvider = { baseUrl },
            loader = loader,
        )

        assertNull(manager.getClientAliases("RSA", null))
        assertNull(manager.chooseClientAlias(arrayOf("RSA"), null, null))
        assertTrue(ClientCertificateManager.allowsHost("music.example.com", baseUrl))

        assertSame(generatedKey, manager.getPrivateKey("cloudflare-mtls"))
        assertSame(generatedKey, manager.getPrivateKey("cloudflare-mtls"))
        assertEquals(1, keyLoads)

        manager.clearCache()
        assertSame(generatedKey, manager.getPrivateKey("cloudflare-mtls"))
        assertEquals(2, keyLoads)

        alias = null
        assertNull(manager.chooseClientAlias(arrayOf("RSA"), null, null))
    }
}
